package com.beingshahariar.gallery

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.ClipData
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.Settings
import android.net.Uri
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.SizeTransform
import androidx.compose.ui.semantics.Role
import android.view.WindowManager
import android.widget.VideoView
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.platform.LocalContext
import coil.request.ImageRequest
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.style.TextOverflow
import java.time.LocalDate
import androidx.compose.ui.graphics.graphicsLayer
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.graphics.ImageDecoder
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.Lifecycle
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.pager.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import coil.compose.AsyncImage
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.*
import kotlinx.coroutines.tasks.await

class MainActivity : FragmentActivity() {
    private lateinit var repo: MediaRepository
    private var locked by mutableStateOf(false)
    private var authMessage by mutableStateOf("")
    private var prompting = false
    private var vaultUnlocked by mutableStateOf(false)
    private var vaultScreenActive = false
    private var vaultEpoch by mutableIntStateOf(0)
    private var awayAt: Long? = null
    private var generation by mutableIntStateOf(0)
    private var resultMessage by mutableStateOf("")
    private var pendingSuccess: (() -> Unit)? = null
    private var mediaOperation by mutableStateOf("")
    private var pendingSuccessMessage = "Changes saved"
    private var pendingCancelMessage = "No media changes made"
    private val externalEditor = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { generation++ }
    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { generation++ }
    private val mediaAction = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        val success=pendingSuccess
        pendingSuccess=null
        mediaOperation=""
        if (it.resultCode == Activity.RESULT_OK) {
            resultMessage = pendingSuccessMessage
            success?.invoke()
        } else resultMessage = pendingCancelMessage
        generation++
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repo = MediaRepository(this)
        locked = repo.prefs.getBoolean("lock", false)
        secureWindow()
        setContent { Gallery() }
        if (locked) window.decorView.post { authenticate() }
    }
    override fun onStop() {
        super.onStop()
        if (::repo.isInitialized) {
            if (!prompting) awayAt = SystemClock.elapsedRealtime()
            vaultUnlocked = false
            vaultEpoch++
            // Do not clear the secure flag while the last private frame may still be visible.
            if(vaultScreenActive || repo.prefs.getBoolean("lock",false)) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
    override fun onStart() {
        super.onStart()
        if (!::repo.isInitialized) return
        val left = awayAt
        awayAt = null
        if (left != null && GalleryRules.shouldLock(repo.prefs.getBoolean("lock", false), SystemClock.elapsedRealtime() - left, repo.prefs.getLong("delay", 0L))) {
            locked = true
            secureWindow()
            window.decorView.post { authenticate() }
        }
        secureWindow()
        generation++
    }
    override fun onResume(){
        super.onResume()
        if(::repo.isInitialized)secureWindow()
    }
    private fun secureWindow() {
        if (locked || vaultUnlocked || vaultScreenActive) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!repo.prefs.getBoolean("lock", false) && !vaultUnlocked && !vaultScreenActive && !locked)
    }
    private fun authenticate(title: String = "Unlock to use Gallery", onSuccess: () -> Unit = { locked = false }) {
        if (prompting) return
        val allowed = BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (BiometricManager.from(this).canAuthenticate(allowed) != BiometricManager.BIOMETRIC_SUCCESS) {
            authMessage = "Set up a secure device PIN or fingerprint in Android settings."
            return
        }
        prompting = true
        BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                prompting = false
                awayAt = null
                authMessage = ""
                onSuccess()
                secureWindow()
            }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                prompting = false
                authMessage = errString.toString()
            }
        }).authenticate(BiometricPrompt.PromptInfo.Builder().setTitle(title).setAllowedAuthenticators(allowed).build())
    }
    private fun openVault(onSuccess: () -> Unit) {
        authenticate("Unlock Private Vault") {
            vaultScreenActive = true
            vaultUnlocked = true
            secureWindow()
            onSuccess()
        }
    }
    private fun allowedMedia(): Boolean {
        fun granted(p: String) = ContextCompat.checkSelfPermission(this,p) == PackageManager.PERMISSION_GRANTED
        return if (Build.VERSION.SDK_INT >= 33) granted(Manifest.permission.READ_MEDIA_IMAGES) || granted(Manifest.permission.READ_MEDIA_VIDEO) || (Build.VERSION.SDK_INT >= 34 && granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)) else granted(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
    private fun askMedia() {
        permissions.launch(when {
            Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
            Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES,Manifest.permission.READ_MEDIA_VIDEO)
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        })
    }
    /** Hand only the selected public media URI to the installed editor. Never export vault data. */
    private fun editInGooglePhotos(item:MediaItem){
        if(item.video)return
        val mime=contentResolver.getType(item.uri)?.takeIf{it.startsWith("image/")}?: "image/*"
        fun intent(action:String,pkg:String?=null)=Intent(action).apply{
            setDataAndType(item.uri,mime)
            clipData=ClipData.newUri(contentResolver,"Gallery photo",item.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if(pkg!=null)setPackage(pkg)
        }
        fun launch(request:Intent):Boolean=try{
            externalEditor.launch(request);true
        }catch(_:ActivityNotFoundException){false}catch(_:SecurityException){false}
        val google="com.google.android.apps.photos"
        if(launch(intent(Intent.ACTION_EDIT,google)))return
        val other=intent(Intent.ACTION_EDIT)
        if(other.resolveActivity(packageManager)!=null&&launch(Intent.createChooser(other,"Edit photo")))return
        if(launch(intent(Intent.ACTION_VIEW,google))){
            resultMessage="Google Photos opened. Tap Edit there."
            return
        }
        resultMessage="No compatible photo editor installed. Install or enable Google Photos."
    }
    private fun hasMediaManagement() = Build.VERSION.SDK_INT >= 31 && MediaStore.canManageMedia(this)
    private fun requestMediaManagement(){
        if(Build.VERSION.SDK_INT < 31){resultMessage="Android 11 requires system confirmation.";return}
        try {
            startActivity(Intent(Settings.ACTION_REQUEST_MANAGE_MEDIA,Uri.parse("package:"+packageName)))
        }catch(_:ActivityNotFoundException){
            resultMessage="Media management settings are not available on this device."
        }catch(_:SecurityException){
            resultMessage="Android did not allow opening media management settings."
        }
    }
    private fun changeMedia(items: List<MediaItem>, operation: String, successMessage: String = "Changes saved", cancelMessage: String = "No media changes made", after: () -> Unit = {}) {
        if(mediaOperation.isNotEmpty())return
        if (items.isEmpty()) { after(); return }
        try {
            val uris = items.map { it.uri }.distinct()
            val request = if (operation == "delete") MediaStore.createDeleteRequest(contentResolver, uris)
                else MediaStore.createTrashRequest(contentResolver, uris, operation == "trash")
            mediaOperation=when(operation){"delete"->"Deleting "+uris.size+" items…";"restore"->"Restoring "+uris.size+" items…";else->"Moving "+uris.size+" items to Trash…"}
            pendingSuccess = after
            pendingSuccessMessage = successMessage
            pendingCancelMessage = cancelMessage
            mediaAction.launch(IntentSenderRequest.Builder(request.intentSender).build())
        } catch (e: Exception) {
            pendingSuccess = null
            mediaOperation=""
            resultMessage = "Unable to change media: " + e.localizedMessage
        }
    }
    private fun moveFolderMedia(items:List<MediaItem>,destination:MediaItem){
        if(mediaOperation.isNotEmpty()||items.isEmpty())return
        val batch=items.distinctBy{it.key}.filter{it.folderKey!=destination.folderKey}
        if(batch.isEmpty())return
        if(batch.any{it.uri.pathSegments.firstOrNull()!=destination.uri.pathSegments.firstOrNull()}){
            resultMessage="Move supports folders on the same storage volume only";return
        }
        try{
            val request=MediaStore.createWriteRequest(contentResolver,batch.map{it.uri})
            mediaOperation="Waiting for folder move permission…"
            pendingSuccessMessage="Moving media…"
            pendingCancelMessage="Move cancelled; files unchanged"
            pendingSuccess={
                lifecycleScope.launch {
                    mediaOperation="Moving "+batch.size+" items…"
                    val moved=withContext(Dispatchers.IO){
                        batch.count{item->runCatching{contentResolver.update(item.uri,android.content.ContentValues().apply{put(MediaStore.MediaColumns.RELATIVE_PATH,destination.folderPath.trimEnd('/')+"/")},null,null)>0}.getOrDefault(false)}
                    }
                    mediaOperation=""
                    resultMessage="Moved "+moved+" / "+batch.size+" items"+if(moved<batch.size)"; Android rejected some moves" else ""
                    generation++
                }
            }
            mediaAction.launch(IntentSenderRequest.Builder(request.intentSender).build())
        }catch(e:Exception){pendingSuccess=null;mediaOperation="";resultMessage="Could not request move: "+e.localizedMessage}
    }
    private val tabs = GalleryRules.tabs
    private val tabIcons = listOf(Icons.Default.PhotoLibrary, Icons.Default.Folder, Icons.Default.DocumentScanner, Icons.Default.Settings)
    @OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
    @Composable
    private fun Gallery() {
        var home by remember { mutableStateOf(repo.prefs.getString("home","Albums") ?: "Albums") }
        var tab by rememberSaveable { mutableStateOf(home) }
        var screen by rememberSaveable { mutableStateOf("") }
        var backStack by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
        var navDirection by remember { mutableIntStateOf(1) }
        val pageState=rememberSaveableStateHolder()
        var theme by remember { mutableStateOf(repo.prefs.getString("theme","System") ?: "System") }
        var dynamic by remember { mutableStateOf(repo.prefs.getBoolean("dynamic",true)) }
        var lockEnabled by remember { mutableStateOf(repo.prefs.getBoolean("lock",false)) }
        var delayMs by remember { mutableLongStateOf(repo.prefs.getLong("delay",0L)) }
        // Keep the legacy setting as the fallback; each screen/folder can override it independently.
        var defaultLayout by remember { mutableStateOf(GalleryLayout.parse(repo.prefs.getString("sharedLayout","Grid"))) }
        var layoutOverrides by remember { mutableStateOf(repo.readMap("layoutOverrides").mapNotNull{(k,v)->v.firstOrNull()?.let{k to it}}.toMap()) }
        fun persistLayouts(value:Map<String,String>){layoutOverrides=value;repo.writeMap("layoutOverrides",value.mapValues{setOf(it.value)})}
        fun setDefaultLayout(value:GalleryLayout){defaultLayout=value;repo.prefs.edit().putString("sharedLayout",value.name).apply()}
        fun setPageLayout(page:String,value:GalleryLayout){persistLayouts(layoutOverrides+(page to value.name))}
        fun resetPageLayout(page:String){persistLayouts(layoutOverrides-page)}
        fun layoutFor(page:String)=GalleryLayout.parse(GalleryRules.layoutChoice(defaultLayout.name,layoutOverrides,page))
        var media by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
        var trash by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
        var favorites by remember { mutableStateOf(repo.getSet("favorites")) }
        var temporary by remember { mutableStateOf(repo.getSet("temporary")) }
        var deadlines by remember { mutableStateOf(repo.readMap("temporaryDeadlines").mapNotNull{(key,v)->v.firstOrNull()?.toLongOrNull()?.let{key to it}}.toMap()) }
        var tempTarget by remember { mutableStateOf<MediaItem?>(null) }
        var tempDuration by remember { mutableLongStateOf(3600000L) }
        var clock by remember { mutableLongStateOf(System.currentTimeMillis()) }
        fun saveTemporary(){repo.putSet("temporary",temporary);repo.writeMap("temporaryDeadlines",deadlines.mapValues{setOf(it.value.toString())})}
        var tags by remember { mutableStateOf(repo.readMap("tags")) }
        var smart by remember { mutableStateOf(repo.readMap("smartCollections")) }
        var smartOverrides by remember { mutableStateOf(repo.readMap("smartOverrides")) }
        var smartAssign by remember { mutableStateOf(false) }
        var batchMove by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
        var smartName by remember { mutableStateOf("") }
        var albums by remember { mutableStateOf(repo.readMap("albums")) }
        var trashedTags by remember { mutableStateOf(repo.readMap("trashedTags")) }
        var ocr by remember { mutableStateOf(repo.readMap("ocr").mapValues { it.value.firstOrNull().orEmpty() }) }
        var filter by rememberSaveable { mutableStateOf("All") }
        var query by rememberSaveable { mutableStateOf("") }
        var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
        var selecting by remember { mutableStateOf(false) }
        var viewer by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
        var closingViewer by remember { mutableStateOf(false) }
        var chrome by remember { mutableStateOf(true) }
        var zoomedKey by remember { mutableStateOf<String?>(null) }
        var initial by remember { mutableIntStateOf(0) }
        var create by remember { mutableStateOf("") }
        var input by remember { mutableStateOf("") }
        var assign by remember { mutableStateOf("") }
        var assignSet by remember { mutableStateOf<Set<String>>(emptySet()) }
        var confirm by remember { mutableStateOf("") }
        var singleMediaTarget by remember { mutableStateOf<MediaItem?>(null) }
        var singleMediaAction by remember { mutableStateOf("") }
        var collectionTarget by remember { mutableStateOf<CollectionTile?>(null) }
        var collectionAction by remember { mutableStateOf("trash") }
        var collectionName by remember { mutableStateOf("") }
        var coverChoices by remember { mutableStateOf(repo.readMap("collectionCovers")) }
        var busy by remember { mutableStateOf(false) }
        var scanStatus by remember { mutableStateOf("") }
        var vaultTransferBusy by remember { mutableStateOf(false) }
        var vaultRefresh by remember { mutableIntStateOf(0) }
        var vaultTarget by remember { mutableStateOf<MediaItem?>(null) }
        val vault = remember { EncryptedVault(this@MainActivity) }
        var notice by remember { mutableStateOf("") }
        val manageAllowed=remember(generation){hasMediaManagement()}
        val scope = rememberCoroutineScope()
        val hasAccess = remember(generation) { allowedMedia() }
        val dark = theme == "Dark" || theme == "AMOLED" || (theme == "System" && isSystemInDarkTheme())
        var colors = if (Build.VERSION.SDK_INT >= 31 && dynamic) {
            if (dark) dynamicDarkColorScheme(this) else dynamicLightColorScheme(this)
        } else if (dark) darkColorScheme() else expressiveLightColorScheme()
        if (theme == "AMOLED") colors = colors.copy(background=Color.Black,surface=Color.Black)
        fun saveTags(value: Map<String,Set<String>>) { tags=value;repo.writeMap("tags",value) }
        fun saveSmart(value: Map<String,Set<String>>) { smart=value;repo.writeMap("smartCollections",value) }
        fun saveAlbums(value: Map<String,Set<String>>) { albums=value;repo.writeMap("albums",value) }
        fun saveTrashTags(value: Map<String,Set<String>>) { trashedTags=value;repo.writeMap("trashedTags",value) }
        fun open(name:String, from:String="") {
            if(name==screen)return
            navDirection=1
            backStack=ArrayList(GalleryRules.pushRoute(backStack,screen,from,name))
            screen=name;selected=emptySet();selecting=false;query=""
        }
        fun closeViewer(){if(!closingViewer&&!vaultTransferBusy){closingViewer=true}}
        fun back() {
            when {
                mediaOperation.isNotEmpty() -> Unit
                viewer.isNotEmpty() -> closeViewer()
                selecting -> { selecting=false;selected=emptySet() }
                screen.isNotEmpty() -> { navDirection=-1;if(screen=="Private Vault"){vaultUnlocked=false;vaultEpoch++};screen=backStack.lastOrNull().orEmpty();backStack=ArrayList(backStack.dropLast(1));query="" }
                tab!=home -> {navDirection=if(tabs.indexOf(home)>tabs.indexOf(tab))1 else -1;tab=home}
                else -> moveTaskToBack(true)
            }
        }
        fun toggleFavorite(item:MediaItem) {
            favorites=if(item.key in favorites) favorites-item.key else favorites+item.key
            repo.putSet("favorites",favorites)
        }
        fun display(item:MediaItem, list:List<MediaItem>) { closingViewer=false;chrome=true;zoomedKey=null;initial=list.indexOf(item).coerceAtLeast(0);viewer=list }
        fun transferVault(items:List<MediaItem>,move:Boolean,requireAuth:Boolean){
            if(vaultTransferBusy||items.isEmpty())return
            fun begin(){
                vaultTransferBusy=true
                scope.launch {
                    val verified=mutableListOf<MediaItem>()
                    var failures=0
                    try {
                        withTimeoutOrNull(2500L){while(!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))delay(50)}
                        for(item in items.distinctBy{it.key}){
                            if(!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)||locked)break
                            try{vault.import(item);verified.add(item)}
                            catch(e:CancellationException){throw e}
                            catch(e:Exception){failures++;notice=e.localizedMessage?:"Could not encrypt image"}
                        }
                        vaultRefresh++
                        if(verified.isNotEmpty()){
                            if(move&&lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)&&!locked){
                                changeMedia(verified,"delete","Moved to encrypted Private Vault","Encrypted copies saved; originals were kept"){
                                    val keys=verified.map{it.key}.toSet()
                                    favorites=favorites-keys;repo.putSet("favorites",favorites)
                                    temporary=temporary-keys;deadlines=deadlines-keys;saveTemporary()
                                    saveTags(tags.mapValues{(_,v)->v-keys})
                                    saveSmart(smart.mapValues{(_,v)->v-keys}.filterValues{it.isNotEmpty()})
                                    smartOverrides=smartOverrides-keys;repo.writeMap("smartOverrides",smartOverrides)
                                    saveAlbums(albums.mapValues{(_,v)->v-keys})
                                    ocr=ocr-keys;repo.writeMap("ocr",ocr.mapValues{setOf(it.value)})
                                    viewer=emptyList()
                                    generation++
                                }
                            } else notice=verified.size.toString()+" encrypted copies saved"+if(failures>0)"; "+failures+" failed" else ""
                        }else if(failures==0)notice="Import interrupted; no originals removed"
                    }finally{vaultTransferBusy=false}
                }
            }
            if(requireAuth)authenticate("Confirm Private Vault"){begin()}else begin()
        }
        DisposableEffect(hasAccess){
            if(!hasAccess)return@DisposableEffect onDispose{}
            val handler=Handler(Looper.getMainLooper())
            val refresh=Runnable{generation++}
            val observer=object:ContentObserver(handler){
                override fun onChange(selfChange:Boolean){handler.removeCallbacks(refresh);handler.postDelayed(refresh,350)}
            }
            val resolver=contentResolver
            resolver.registerContentObserver(MediaStore.Files.getContentUri("external"),true,observer)
            onDispose{handler.removeCallbacks(refresh);resolver.unregisterContentObserver(observer)}
        }
        LaunchedEffect(generation,hasAccess) {
            if(hasAccess) {
                try { val fresh=repo.load(false);val freshTrash=repo.load(true);media=fresh;trash=freshTrash }
                catch(e:CancellationException){throw e}
                catch(e:SecurityException){media=emptyList();trash=emptyList();viewer=emptyList();selected=emptySet();selecting=false;notice="Media access changed. Check Gallery permissions."}
                catch(e:Exception) { notice="Unable to load media: "+e.localizedMessage }
            } else { media=emptyList();trash=emptyList();viewer=emptyList();selected=emptySet();selecting=false }
        }
        LaunchedEffect(notice) { if(notice.isNotBlank()) { delay(2000);notice="" } }
        LaunchedEffect(resultMessage) { if(resultMessage.isNotBlank()) { notice=resultMessage;resultMessage="" } }
        val screenshots=remember(media){media.filter{it.screenshot}}
        val albumTiles=remember(media,favorites,albums,coverChoices){
            val favoriteMedia=media.filter{!it.screenshot&&it.key in favorites}
            val folders=media.groupBy{it.folderKey}.entries.sortedWith(compareBy<Map.Entry<String,List<MediaItem>>>{if(it.value.firstOrNull()?.folder.equals("Camera",true))0 else 1}.thenByDescending{it.value.firstOrNull()?.date?:0L}.thenBy{it.key.lowercase()})
            listOf(CollectionTile("favorites","Favorites",favoriteMedia.size,favoriteMedia.firstOrNull(),"Album Favorites"))+
                folders.map{(key,items)->CollectionTile("folder:"+key,items.first().folder,items.size,items.firstOrNull(),if(items.all{it.screenshot})"SnapKit" else "Folder:"+key)}+
                albums.map{(name,ids)->val items=media.filter{it.key in ids};CollectionTile("custom:"+name,name,items.size,items.firstOrNull(),"Album:"+name)}
        }
        val smartTiles=remember(screenshots,smart,coverChoices){
            val byKey=screenshots.associateBy{it.key}
            smart.toSortedMap().mapNotNull{(name,ids)->val items=ids.mapNotNull{byKey[it]}.sortedByDescending{it.date};if(items.isEmpty())null else CollectionTile("smart:"+name,name,items.size,items.firstOrNull(),"Smart:"+name)}
        }
        val unsortedCount=remember(screenshots,smart){val classified=smart.values.flatten().toHashSet();screenshots.count{it.key !in classified}}
        val route=screen.ifBlank{tab}
        LaunchedEffect(route,tempTarget){if(route=="Temporary"||tempTarget!=null)while(true){clock=System.currentTimeMillis();delay(1000)}}
        LaunchedEffect(route){
            if(route=="Private Vault"){vaultScreenActive=true;secureWindow()}
            else if(vaultScreenActive){vaultUnlocked=false;delay(GalleryMotion.Navigate.toLong()+100L);vaultScreenActive=false;secureWindow()}
        }
        fun visibleFor(route:String,photoFilter:String=filter):List<MediaItem> = when {
            route=="Trash" -> trash
            route=="Album Favorites" -> media.filter{!it.screenshot && it.key in favorites}
            route=="Screenshot Favorites" -> screenshots.filter{it.key in favorites}
            route=="All Screenshots" -> screenshots
            route=="Temporary" -> screenshots.filter{it.key in temporary}
            route=="Unsorted" -> screenshots.filter{s->smart.values.none{s.key in it}}
            route.startsWith("Smart:") -> screenshots.filter{it.key in smart[route.substringAfter(':')].orEmpty()}
            route=="Search Text" -> screenshots.filter{ocr[it.key].orEmpty().contains(query,true)}
            route=="Search" -> media.filter{it.name.contains(query,true)||it.folder.contains(query,true)||ocr[it.key].orEmpty().contains(query,true)}
            route.startsWith("Tag:") -> screenshots.filter{it.key in tags[route.substringAfter(':')].orEmpty()}
            route.startsWith("Folder:") -> media.filter{it.folderKey==route.substringAfter(':')}
            route.startsWith("Album:") -> media.filter{it.key in albums[route.substringAfter(':')].orEmpty()}
            route=="Photos" -> if(photoFilter=="All")media else media.filter{
                GalleryRules.photoFilterMatches(photoFilter,it.video,it.screenshot,it.key in favorites)
            }
            else -> media
        }
        val visible=remember(route,media,trash,favorites,temporary,tags,smart,albums,ocr,filter,query){visibleFor(route)}
        LaunchedEffect(locked){if(locked&&closingViewer){viewer=emptyList();closingViewer=false}}
        BackHandler(enabled=true) { if(locked) moveTaskToBack(true) else back() }
        GalleryExpressiveTheme(colors) {
            val selectionPadding by animateDpAsState(if(selecting)if(screen.isNotBlank())96.dp else 8.dp else 0.dp,tween(280,easing=GalleryMotion.Ease),label="selectionPadding")
            if(locked) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally) {
                        Icon(Icons.Default.Lock,null,Modifier.size(54.dp),tint=MaterialTheme.colorScheme.primary)
                        Text("Gallery Locked",style=MaterialTheme.typography.headlineMedium,modifier=Modifier.padding(14.dp))
                        OutlinedButton(onClick={authenticate()},modifier=Modifier.fillMaxWidth().padding(horizontal=32.dp,vertical=8.dp).heightIn(min=56.dp),shape=MaterialTheme.shapes.large){Text("Unlock",style=MaterialTheme.typography.titleMedium)}
                        if(authMessage.isNotBlank()) Text(authMessage,Modifier.padding(16.dp))
                    }
                }
                return@GalleryExpressiveTheme
            }
            Box(Modifier.fillMaxSize()) {
            Scaffold(modifier=Modifier,containerColor=MaterialTheme.colorScheme.background) { padding ->
                Box(Modifier.padding(padding).fillMaxSize()) {
                Column(Modifier.fillMaxSize().padding(horizontal=12.dp)) {
                    if(!hasAccess && tab!="Settings"){Text("Allow photo and video access to see your gallery.",Modifier.padding(8.dp));Button({askMedia()}){Text("Allow media access")}}
                    AnimatedContent(targetState=route,modifier=Modifier.weight(1f).fillMaxWidth(),transitionSpec={
                        if(initialState=="Private Vault"||targetState=="Private Vault") fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                        else {
                            val tabDirection=GalleryRules.tabDirection(initialState,targetState)
                            val direction=tabDirection?:navDirection
                            if(tabDirection!=null){
                                // Synchronized horizontal motion in a fixed viewport, independent of click history.
                                ((fadeIn(tween(300,easing=GalleryMotion.Ease))+slideInHorizontally(tween(GalleryMotion.Navigate,easing=GalleryMotion.Ease)){direction*it/10}) togetherWith (fadeOut(tween(240,easing=GalleryMotion.Ease))+slideOutHorizontally(tween(GalleryMotion.Navigate,easing=GalleryMotion.Ease)){-direction*it/10})).using(null)
                            }else if(initialState !in tabs && targetState in tabs){
                                // Folder-to-root uses a fixed-size crossfade; nav returns as an overlay, not a resize.
                                (fadeIn(tween(300,easing=GalleryMotion.Ease)) togetherWith fadeOut(tween(220,easing=GalleryMotion.Ease))).using(null)
                            }else{
                                ((fadeIn(tween(260,easing=GalleryMotion.Ease))+slideInHorizontally(tween(300,easing=GalleryMotion.Ease)){direction*it/22}) togetherWith (fadeOut(tween(210,easing=GalleryMotion.ExitEase))+slideOutHorizontally(tween(270,easing=GalleryMotion.Ease)){-direction*it/26})).using(null)
                            }
                        }
                    },label="navigation") { page ->
                      pageState.SaveableStateProvider(page){
                        val pageVisible=remember(page,media,trash,favorites,temporary,tags,smart,albums,ocr,filter,query){visibleFor(page)}
                        val pageLayout=layoutFor(page)
                        Column(Modifier.fillMaxSize().padding(bottom=if(page in tabs)88.dp else 0.dp)) {
                            // Keep page headers inside the fixed-size transition container.
                            // Summary cards are the only top bar on Photos, Albums and SnapKit.
                            if(page !in listOf("Photos","Albums","SnapKit")){
                                GalleryTopBar(title={Text(if(page.startsWith("Folder:"))media.firstOrNull{it.folderKey==page.substringAfter(':')}?.folder?:"Folder" else page.substringAfter(':'),style=MaterialTheme.typography.headlineSmall,maxLines=1,overflow=TextOverflow.Ellipsis)},
                                    navigationIcon={if(page !in tabs)IconButton({back()}){Icon(Icons.Default.ArrowBack,"Back")}},
                                    actions={
                                        if(page=="Screenshot Tags")IconButton({create="Tag";input=""}){Icon(Icons.Default.Add,"Create tag")}
                                        if(page.startsWith("Tag:"))IconButton({confirm="tag"}){Icon(Icons.Default.Delete,"Delete tag")}
                                        if(page!="Search"&&page!="Private Vault")IconButton({open("Search",screen)}){Icon(Icons.Default.Search,"Search")}
                                        if(page!="Trash"&&page!="Private Vault")IconButton({open("Trash",screen)}){Icon(Icons.Default.DeleteOutline,"Trash")}
                                        if(page=="Trash"||page.startsWith("Folder:")||page.startsWith("Album:")||page.startsWith("Smart:")||page.startsWith("Tag:")||page in listOf("All Media","All Screenshots","Album Favorites","Screenshot Favorites","Temporary","Unsorted"))LayoutPicker(pageLayout,{setPageLayout(page,it)},onDefault={resetPageLayout(page)})
                                    })
                            }
                            when(page) {
                                "Settings" -> Column(Modifier.verticalScroll(rememberScrollState())) {
                                    Text("Appearance",style=MaterialTheme.typography.titleLarge,modifier=Modifier.padding(vertical=12.dp))
                                    Row(Modifier.horizontalScroll(rememberScrollState())) { listOf("System","Light","Dark","AMOLED").forEach{t->FilterChip(theme==t,{theme=t;repo.prefs.edit().putString("theme",t).apply()},{Text(t)},modifier=Modifier.padding(end=5.dp))} }
                                    ListItem(headlineContent={Text("Dynamic colors")},trailingContent={Switch(dynamic,{dynamic=it;repo.prefs.edit().putBoolean("dynamic",it).apply()})})
                                    HorizontalDivider()
                                    ListItem(headlineContent={Text("App Lock")},supportingContent={Text("Device fingerprint or PIN")},trailingContent={Switch(lockEnabled,{desired->authenticate{lockEnabled=desired;repo.prefs.edit().putBoolean("lock",desired).apply();secureWindow()}})})
                                    if(authMessage.isNotBlank())Text(authMessage)
                                    ListItem(headlineContent={Text("Auto Lock")},supportingContent={Text(delayLabel(delayMs))},leadingContent={Icon(Icons.Default.LockClock,null)},modifier=Modifier.galleryClickable{open("Auto Lock")})
                                    ListItem(headlineContent={Text("Home Screen")},supportingContent={Text(home)},leadingContent={Icon(Icons.Default.Home,null)},modifier=Modifier.galleryClickable{open("Home Screen")})
                                    ListItem(headlineContent={Text("Media permission")},modifier=Modifier.galleryClickable{askMedia()})
                                    ListItem(headlineContent={Text("Manage media without repeated prompts")},supportingContent={Text(if(manageAllowed)"Allowed · Gallery still asks before destructive actions" else if(Build.VERSION.SDK_INT>=31)"Allow once in Android settings to avoid repeated system confirmations" else "Android 11 requires system confirmation")},leadingContent={Icon(Icons.Default.Security,null)},trailingContent={if(manageAllowed)Icon(Icons.Default.CheckCircle,"Allowed") else if(Build.VERSION.SDK_INT>=31)Icon(Icons.Default.ChevronRight,null)},modifier=Modifier.galleryClickable{requestMediaManagement()})
                                    ListItem(headlineContent={Text("Gallery Layout")},supportingContent={Text(defaultLayout.title+" · fallback for screens without a custom layout")},leadingContent={Icon(Icons.Default.GridView,null)},trailingContent={Icon(Icons.Default.ChevronRight,null)},modifier=Modifier.galleryClickable{open("Gallery Layout")})
                                    ListItem(headlineContent={Text("Private Vault")},supportingContent={Text("Private photos and videos")},modifier=Modifier.galleryClickable{openVault{open("Private Vault")}})
                                    Text("Gallery 1.0.22 · Material 3 Expressive",Modifier.padding(16.dp))
                                }
                                "Gallery Layout" -> Column{
                                    Text("Default layout",style=MaterialTheme.typography.titleLarge,modifier=Modifier.padding(12.dp))
                                    Text("Custom tab and folder layouts are kept when this default changes.",Modifier.padding(horizontal=12.dp,vertical=6.dp),style=MaterialTheme.typography.bodyMedium)
                                    GalleryLayout.entries.forEach{mode->ListItem(headlineContent={Text(mode.title)},trailingContent={RadioButton(defaultLayout==mode,{setDefaultLayout(mode)})},modifier=Modifier.galleryClickable{setDefaultLayout(mode)})}
                                }
                                "Private Vault" -> key(vaultEpoch) {
                                    if(vaultUnlocked) VaultScreen(vault,media,onNotice={notice=it},onExport={generation++},onImport={items,move->transferVault(items,move,true)},refresh=vaultRefresh,transferBusy=vaultTransferBusy,onReauthenticate={openVault{vaultEpoch++}},layout=pageLayout,onLayout={setPageLayout(page,it)},onDefaultLayout={resetPageLayout(page)})
                                    else Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally){Icon(Icons.Default.Lock,null,Modifier.size(48.dp));Text("Private Vault Locked");OutlinedButton(onClick={openVault{}},modifier=Modifier.fillMaxWidth().padding(horizontal=32.dp,vertical=12.dp).heightIn(min=56.dp),shape=MaterialTheme.shapes.large){Text("Unlock",style=MaterialTheme.typography.titleMedium)}}
                                }
                                "Home Screen" -> tabs.forEach{t->ListItem(headlineContent={Text(t)},trailingContent={RadioButton(home==t,{home=t;repo.prefs.edit().putString("home",t).apply()})},modifier=Modifier.galleryClickable{home=t;repo.prefs.edit().putString("home",t).apply()})}
                                "Auto Lock" -> {
                                    Text("Automatically lock after leaving Gallery",Modifier.padding(12.dp))
                                    GalleryRules.delays.forEach{ms->ListItem(headlineContent={Text(delayLabel(ms))},trailingContent={RadioButton(delayMs==ms,{delayMs=ms;repo.prefs.edit().putLong("delay",ms).apply()})},modifier=Modifier.galleryClickable{delayMs=ms;repo.prefs.edit().putLong("delay",ms).apply()})}
                                }
                                "Albums" -> Column(Modifier.fillMaxSize()) {
                                    Banner("Albums",media.size,pageLayout,{setPageLayout(page,it)},onSearch={open("Search")},onTrash={open("Trash")},onDefaultLayout={resetPageLayout(page)}){open("All Media")}
                                    Shortcuts(listOf("Create Album","Favorites","Private Vault","Trash"),listOf(Icons.Default.CreateNewFolder,Icons.Default.Favorite,Icons.Default.Lock,Icons.Default.Delete)){i->when(i){0->{create="Album";input=""};1->open("Album Favorites");2->openVault{open("Private Vault")};3->open("Trash")}}
                                    CollectionSection("Albums",pageLayout,remember(albumTiles,media,coverChoices){val byKey=media.associateBy{it.key};albumTiles.map{tile->tile.copy(cover=coverChoices[tile.key]?.firstNotNullOfOrNull{byKey[it]}?:tile.cover)}},modifier=Modifier.weight(1f),onAction={tile,action->collectionName=tile.title;collectionAction=action;collectionTarget=tile}){tile->
                                        if(tile.route=="SnapKit"){navDirection=1;tab="SnapKit";screen="";backStack=arrayListOf()}else open(tile.route)
                                    }
                                }
                                "SnapKit" -> Column(Modifier.fillMaxSize()) {
                                    Banner("SnapKit",screenshots.size,pageLayout,{setPageLayout(page,it)},onSearch={open("Search")},onTrash={open("Trash")},onDefaultLayout={resetPageLayout(page)}){open("All Screenshots")}
                                    Shortcuts(listOf("Search Text","Tags","Favorites","Temporary"),listOf(Icons.Default.Search,Icons.Default.Label,Icons.Default.Favorite,Icons.Default.Schedule)){i->open(listOf("Search Text","Screenshot Tags","Screenshot Favorites","Temporary")[i])}
                                    val organizeControl: @Composable ()->Unit = { FilledTonalButton(enabled=!busy&&hasAccess,onClick={
                                        busy=true;scanStatus="Reading screenshot library…"
                                        scope.launch {
                                            var processed=0;var matched=0;var failed=0
                                            val recognizer=TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                                            val labeler=ImageLabeling.getClient(ImageLabelerOptions.Builder().setConfidenceThreshold(.50f).build())
                                            try {
                                                val fresh=repo.load(false);media=fresh
                                                val pending=fresh.filter{it.screenshot}
                                                val next=linkedMapOf<String,MutableSet<String>>()
                                                val previous=smart
                                                val scannedText=ocr.toMutableMap()
                                                val revisions=repo.readMap("smartRevisions").mapValues{it.value.firstOrNull().orEmpty()}.toMutableMap()
                                                val oldCategory=previous.flatMap{(name,keys)->keys.map{it to name}}.toMap()
                                                var lastProgress=0L
                                                for(item in pending){
                                                    val now=SystemClock.elapsedRealtime()
                                                    if(now-lastProgress>=100||processed==0){scanStatus="Analyzing "+(processed+1)+" / "+pending.size;lastProgress=now}
                                                    val revision=item.modified.toString()+":"+item.bytes
                                                    val manual=smartOverrides[item.key]?.firstOrNull()
                                                    val cached=oldCategory[item.key]?.takeIf{item.modified>0&&item.bytes>0&&revisions[item.key]==revision}
                                                    if(manual!=null||cached!=null){next.getOrPut(manual?:cached!!){linkedSetOf()}.add(item.key);matched++;processed++;if(processed%32==0)yield();continue}
                                                    try{
                                                        val bitmap=withContext(Dispatchers.IO){
                                                            ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver,item.uri)){decoder,info,_->
                                                                decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
                                                                val scale=minOf(1f,2200f/maxOf(info.size.width,info.size.height))
                                                                decoder.setTargetSize(maxOf(1,(info.size.width*scale).toInt()),maxOf(1,(info.size.height*scale).toInt()))
                                                            }
                                                        }
                                                        val image=InputImage.fromBitmap(bitmap,0)
                                                        var succeeded=false
                                                        val extracted=try{recognizer.process(image).await().text.also{succeeded=true}}catch(e:CancellationException){throw e}catch(e:Exception){null}
                                                        val labels=try{labeler.process(image).await().map{VisualLabel(it.text,it.confidence)}.also{succeeded=true}}catch(e:CancellationException){throw e}catch(e:Exception){emptyList()}
                                                        if(extracted!=null)scannedText[item.key]=extracted
                                                        val category=smartOverrides[item.key]?.firstOrNull() ?: withContext(Dispatchers.Default){GalleryRules.classify(extracted.orEmpty(),labels)}
                                                        if(category!=null){next.getOrPut(category){linkedSetOf()}.add(item.key);if(succeeded)revisions[item.key]=revision;matched++}
                                                        else if(!succeeded){failed++;previous.filterValues{item.key in it}.keys.forEach{next.getOrPut(it){linkedSetOf()}.add(item.key)}}
                                                    }catch(e:CancellationException){throw e}catch(e:Exception){failed++;previous.filterValues{item.key in it}.keys.forEach{next.getOrPut(it){linkedSetOf()}.add(item.key)}}
                                                    processed++
                                                }
                                                saveSmart(next.mapValues{it.value.toSet()})
                                                val pendingKeys=pending.mapTo(hashSetOf()){it.key}
                                                ocr=scannedText.filterKeys{it in pendingKeys}
                                                repo.writeMap("ocr",ocr.mapValues{setOf(it.value)})
                                                repo.writeMap("smartRevisions",revisions.filterKeys{it in pendingKeys}.mapValues{setOf(it.value)})
                                                val unsorted=pending.count{s->smart.values.none{s.key in it}}
                                                notice="Scan complete. "+matched+" organized · "+unsorted+" unsorted"+if(failed>0)" · "+failed+" unreadable" else ""
                                            }catch(e:CancellationException){throw e}catch(e:Exception){notice="Scan failed: "+(e.localizedMessage?:"Unable to read images")}
                                            finally {recognizer.close();labeler.close();busy=false;scanStatus=""}
                                        }
                                    },modifier=Modifier.fillMaxWidth().padding(vertical=12.dp)){
                                        if(busy)CircularProgressIndicator(Modifier.size(20.dp),strokeWidth=2.dp)else Icon(Icons.Default.AutoAwesome,null)
                                        Spacer(Modifier.width(8.dp));Text(if(busy)scanStatus.ifBlank{"Organizing…"} else "Smart Organization",style=MaterialTheme.typography.labelLarge)
                                    }

                                    }
                                    CollectionSection("Smart Collections",pageLayout,remember(smartTiles,screenshots,coverChoices){val byKey=screenshots.associateBy{it.key};smartTiles.map{tile->tile.copy(cover=coverChoices[tile.key]?.firstNotNullOfOrNull{byKey[it]}?:tile.cover)}},modifier=Modifier.weight(1f),leading=organizeControl,footer={
                                        if(unsortedCount>0)ListItem(headlineContent={Text("Unsorted")},supportingContent={Text(unsortedCount.toString()+" screenshots")},leadingContent={Icon(Icons.Default.FolderOpen,null)},modifier=Modifier.galleryClickable{open("Unsorted")})
                                    },onAction={tile,action->collectionName=tile.title;collectionAction=action;collectionTarget=tile}){open(it.route)}
                                }
                                "Screenshot Tags" -> Column(Modifier.verticalScroll(rememberScrollState())){
                                    if(tags.isEmpty())Text("Tap + to create your first tag",Modifier.padding(16.dp))
                                    tags.forEach{(name,ids)->ListItem(headlineContent={Text(name)},supportingContent={Text(ids.size.toString()+" screenshots")},leadingContent={Icon(Icons.Default.Label,null)},trailingContent={CollectionOverflow(allowRename=true){action->collectionName=name;collectionAction=action;collectionTarget=CollectionTile("tag:"+name,name,ids.size,null,"Tag:"+name)}},modifier=Modifier.galleryClickable{open("Tag:"+name,"Screenshot Tags")})}
                                }
                                else -> {
                                    if(page=="Photos"){
                                        PhotosSummary(media,pageLayout,{setPageLayout(page,it)},onSearch={open("Search")},onTrash={open("Trash")},onDefaultLayout={resetPageLayout(page)})
                                        Row(Modifier.horizontalScroll(rememberScrollState())){GalleryRules.photoFilters.forEach{f->FilterChip(filter==f,{
                                            if(page==route&&filter!=f){selected=emptySet();selecting=false;filter=f}
                                        },{Text(f)},modifier=Modifier.padding(end=6.dp))}}
                                    }
                                    if(page=="Search"||page=="Search Text")OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),label={Text(if(page=="Search Text")"Search extracted text" else "Search photos and videos")},singleLine=true)
                                    if(page.startsWith("Tag:")||page.startsWith("Album:"))Button({assign=page;assignSet=emptySet()}){Icon(Icons.Default.Add,null);Text("Add media")}
                                    if(page=="Trash"){
                                        Shortcuts(listOf("Select","Select All","Restore All","Empty Trash"),listOf(Icons.Default.CheckBoxOutlineBlank,Icons.Default.SelectAll,Icons.Default.Restore,Icons.Default.DeleteForever)){i->when(i){0->{selecting=!selecting;selected=emptySet()};1->{selecting=true;selected=(trash.map{it.key}+trashedTags.keys.map{"tag:"+it}).toSet()};2->confirm="restoreAll";3->confirm="empty"}}
                                        if(trashedTags.isNotEmpty())Column(Modifier.heightIn(max=160.dp).verticalScroll(rememberScrollState())){
                                            trashedTags.forEach{(name,_)->ListItem(headlineContent={Text("Tag: "+name)},leadingContent={if(selecting)Checkbox("tag:"+name in selected,{v->selected=if(v)selected+("tag:"+name)else selected-("tag:"+name)})},trailingContent={Row{IconButton({saveTags(tags+(name to (tags[name].orEmpty()+trashedTags[name].orEmpty())));saveTrashTags(trashedTags-name)}){Icon(Icons.Default.Restore,"Restore tag")};IconButton({confirm="deleteTag:"+name}){Icon(Icons.Default.DeleteForever,"Delete tag permanently")}}})}
                                        }
                                    }
                                    if(page=="Photos"){
                                        // The summary and filter row are siblings, never part of the moving content.
                                        // A fixed clipping viewport prevents scrolled or outgoing thumbnails crossing them.
                                        val filterState=rememberSaveableStateHolder()
                                        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()){
                                            AnimatedContent(targetState=filter,modifier=Modifier.fillMaxSize(),transitionSpec={
                                                val direction=GalleryRules.photoFilterDirection(initialState,targetState)
                                                ((fadeIn(tween(300,easing=GalleryMotion.Ease))+slideInHorizontally(tween(GalleryMotion.Navigate,easing=GalleryMotion.Ease)){direction*it/10}) togetherWith
                                                    (fadeOut(tween(240,easing=GalleryMotion.Ease))+slideOutHorizontally(tween(GalleryMotion.Navigate,easing=GalleryMotion.Ease)){-direction*it/10})).using(null)
                                            },label="photoFilterSlide"){category->
                                                filterState.SaveableStateProvider(category){
                                                    val categoryMedia=remember(category,media,favorites){visibleFor("Photos",category)}
                                                    val interactive=page==route&&category==filter
                                                    MediaGrid(categoryMedia,false,if(interactive)selected else emptySet(),Modifier.fillMaxSize().clipToBounds(),
                                                        onClick={item->if(interactive){if(selecting)selected=if(item.key in selected)selected-item.key else selected+item.key else display(item,categoryMedia)}},
                                                        onLong={item->if(interactive){selecting=true;selected=if(item.key in selected)selected-item.key else selected+item.key}},
                                                        favorites=favorites,layout=pageLayout,dateSections=true,
                                                        onFavorite=if(interactive){{item->toggleFavorite(item)}}else null,
                                                        selectionMode=selecting&&interactive,selectionPadding=if(interactive)selectionPadding else 0.dp,
                                                        onMediaAction=if(interactive){{item,action->if(mediaOperation.isEmpty()){singleMediaTarget=item;singleMediaAction=action}}}else null,
                                                        itemFades=false)
                                                }
                                            }
                                        }
                                    }else{
                                    MediaGrid(pageVisible,false,if(page==route)selected else emptySet(),Modifier.weight(1f),onClick={item->if(page==route){if(selecting)selected=if(item.key in selected)selected-item.key else selected+item.key else if(page=="Trash"){selecting=true;selected=setOf(item.key)}else display(item,pageVisible)}},onLong={item->if(page==route){selecting=true;selected=if(item.key in selected)selected-item.key else selected+item.key}},favorites=favorites,trash=page=="Trash",layout=pageLayout,dateSections=page!="Trash",deadlines=if(page=="Temporary")deadlines else emptyMap(),now=clock,onFavorite=if(page=="Trash")null else { item->if(page==route)toggleFavorite(item) },selectionMode=selecting&&page==route,selectionPadding=if(page==route)selectionPadding else 0.dp,onMediaAction={item,action->if(page==route&&mediaOperation.isEmpty()){singleMediaTarget=item;singleMediaAction=action}})
                                    }
                                }
                            }
                        }
                      }
                    }
                }
                // Independent overlay bars avoid resizing the outgoing/incoming page during navigation.
                AnimatedVisibility(visible=screen.isBlank()&&!selecting,modifier=Modifier.align(Alignment.BottomCenter),enter=slideInVertically(tween(320,delayMillis=120,easing=GalleryMotion.Ease)){it}+fadeIn(tween(240,delayMillis=120)),exit=slideOutVertically(tween(230,easing=GalleryMotion.Ease)){it}+fadeOut(tween(180))){
                    Surface(shape=MaterialTheme.shapes.extraLarge,color=MaterialTheme.colorScheme.surfaceContainer,contentColor=MaterialTheme.colorScheme.onSurface,modifier=Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=4.dp)){
                    NavigationBar(containerColor=Color.Transparent,tonalElevation=0.dp,windowInsets=WindowInsets(0,0,0,0)) {
                        tabs.forEachIndexed { i,t ->
                            val interaction=remember{MutableInteractionSource()}
                            val tileColor by animateColorAsState(if(tab==t)galleryTileColor() else Color.Transparent,tween(260,easing=GalleryMotion.Ease),label="navTileColor")
                            NavigationBarItem(selected=tab==t,modifier=Modifier.padding(horizontal=2.dp,vertical=4.dp).clip(MaterialTheme.shapes.large).background(tileColor),onClick={if(tab!=t){navDirection=if(i>tabs.indexOf(tab))1 else -1;tab=t;backStack=arrayListOf();selected=emptySet();selecting=false}},icon={Icon(tabIcons[i],t,Modifier.galleryPress(interaction,pressedScale=.9f),tint=if(tab==t)galleryTileContentColor() else MaterialTheme.colorScheme.onSurfaceVariant)},label={Text(t,style=MaterialTheme.typography.labelMedium)},interactionSource=interaction,colors=NavigationBarItemDefaults.colors(indicatorColor=Color.Transparent,selectedIconColor=galleryTileContentColor(),selectedTextColor=galleryTileContentColor(),unselectedTextColor=MaterialTheme.colorScheme.onSurfaceVariant))
                        }
                    }
                    }
                }
                Box(Modifier.align(Alignment.BottomCenter)){
                    val selectedMedia=remember(visible,selected){visible.filter{it.key in selected}}
                    SelectionActionBar(visible=selecting,count=selected.size,trash=route=="Trash",
                        onAll={selected=(visible.map{it.key}+if(route=="Trash")trashedTags.keys.map{"tag:"+it}else emptyList()).toSet()},
                        onRestore={confirm="restoreSelected"},onDelete={confirm=if(route=="Trash")"deleteSelected" else "trashSelected"},onCancel={selecting=false;selected=emptySet()},
                        onSmart=if(route!="Trash"){{if(selectedMedia.isNotEmpty()&&mediaOperation.isEmpty()){
                            if(route=="Unsorted"||route=="All Screenshots"||route.startsWith("Smart:")){smartName="";smartAssign=true}
                            else batchMove=selectedMedia
                        }}}else null,
                        onShare=if(route!="Trash"){{if(selectedMedia.isNotEmpty())try{
                            shareMedia(this@MainActivity,selectedMedia.map{it.uri},selectedMedia.map{if(it.video)"video/*" else "image/*"})
                        }catch(e:Exception){notice=e.localizedMessage?:"Unable to share selected media"}}}else null,
                        mediaActionsEnabled=selectedMedia.isNotEmpty()&&mediaOperation.isEmpty())
                }
                Box(Modifier.align(Alignment.BottomCenter).padding(horizontal=12.dp,vertical=12.dp).padding(bottom=(if(screen.isBlank())88.dp else 0.dp)+selectionPadding)){GalleryNotice(mediaOperation.ifBlank{notice})}
                }
            }
            if(viewer.isNotEmpty()) {
                val list=viewer
                val pager=rememberPagerState(initialPage=initial.coerceIn(0,list.lastIndex),pageCount={list.size})
                val item=list[pager.currentPage]
                LaunchedEffect(pager.settledPage){initial=pager.settledPage;zoomedKey=null}
                val viewerProgress=remember{Animatable(0f)}
                LaunchedEffect(closingViewer){
                    viewerProgress.animateTo(if(closingViewer)0f else 1f,tween(if(closingViewer)300 else 380,easing=GalleryMotion.Ease))
                    if(closingViewer){viewer=emptyList();closingViewer=false;zoomedKey=null}
                }
                Box(Modifier.fillMaxSize().graphicsLayer{alpha=viewerProgress.value}.background(Color.Black).windowInsetsPadding(WindowInsets.safeDrawing)){
                    HorizontalPager(state=pager,beyondViewportPageCount=1,key={list[it].key},userScrollEnabled=!closingViewer&&!vaultTransferBusy&&zoomedKey!=item.key,modifier=Modifier.fillMaxSize()) { index ->
                        val current=list[index]
                        Box(Modifier.fillMaxSize().graphicsLayer{val scale=.86f+.14f*viewerProgress.value;scaleX=scale;scaleY=scale}){
                            if(current.video){
                                if(index==pager.settledPage)GalleryVideoPlayer(uri=current.uri,modifier=Modifier.fillMaxSize(),controls=chrome,controlsBottom=82.dp,onTap={chrome=!chrome},active=!closingViewer)
                                else MediaThumbnail(current,Modifier.fillMaxSize())
                            }else GalleryZoomPhoto(current,Modifier.fillMaxSize(),refreshKey=generation,onTap={chrome=!chrome},onZoomChanged={zoomed->
                                if(index==pager.currentPage){if(zoomed)zoomedKey=current.key else if(zoomedKey==current.key)zoomedKey=null}
                            })
                        }
                    }
                    AnimatedVisibility(visible=chrome&&!closingViewer,modifier=Modifier.align(Alignment.TopCenter),enter=fadeIn(tween(230))+slideInVertically(tween(320,easing=GalleryMotion.Ease)){-it},exit=fadeOut(tween(170))+slideOutVertically(tween(260,easing=GalleryMotion.Ease)){-it}){
                        GalleryTopBar(title={Text(item.name,maxLines=1,overflow=TextOverflow.Ellipsis)},navigationIcon={IconButton({closeViewer()}){Icon(Icons.Default.ArrowBack,"Back")}},actions={Text((pager.currentPage+1).toString()+" / "+list.size,Modifier.padding(end=12.dp))},accent=true)
                    }
                    AnimatedVisibility(visible=chrome&&!closingViewer,modifier=Modifier.align(Alignment.BottomCenter),enter=fadeIn(tween(230))+slideInVertically(tween(320,easing=GalleryMotion.Ease)){it},exit=fadeOut(tween(170))+slideOutVertically(tween(260,easing=GalleryMotion.Ease)){it}){
                        Surface(shape=MaterialTheme.shapes.extraLarge,color=galleryTileColor(),contentColor=galleryTileContentColor(),modifier=Modifier.fillMaxWidth().padding(horizontal=8.dp,vertical=6.dp)){
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically){
                                ViewerAction(if(item.key in favorites)Icons.Default.Favorite else Icons.Default.FavoriteBorder,"Favorite",{toggleFavorite(item)},Modifier.weight(1f),accent=true,active=item.key in favorites)
                                ViewerAction(Icons.Default.Share,"Share",{
                                    try{shareMedia(this@MainActivity,listOf(item.uri),listOf(if(item.video)"video/*" else "image/*"))}catch(e:Exception){notice=e.localizedMessage?:"Unable to share media"}
                                },Modifier.weight(1f),accent=true)
                                if(!item.video)ViewerAction(Icons.Default.Edit,"Edit",{editInGooglePhotos(item)},Modifier.weight(1f),accent=true)
                                ViewerAction(Icons.Default.Lock,"Vault",{vaultTarget=item},Modifier.weight(1f),accent=true,enabled=!vaultTransferBusy)
                                if(item.screenshot)ViewerAction(Icons.Default.Schedule,"Temp",{tempDuration=3600000L;tempTarget=item},Modifier.weight(1f),accent=true,active=item.key in temporary)
                                ViewerAction(Icons.Default.DeleteOutline,"Trash",{selected=setOf(item.key);confirm="viewerTrash"},Modifier.weight(1f),accent=true,destructive=true)
                            }
                        }
                    }
                    Box(Modifier.align(Alignment.BottomCenter).padding(bottom=if(chrome)88.dp else 12.dp)){GalleryNotice(mediaOperation.ifBlank{notice})}
                }
                if(confirm=="viewerTrash"){
                    val batch=list.filter{it.key in selected}
                    MediaActionSheet(action=MediaSheetAction.Trash,count=batch.size,onDismiss={confirm=""},onConfirm={
                        confirm=""
                        changeMedia(batch,"trash",successMessage="Moved to Trash"){selected=emptySet();closeViewer()}
                    })
                }
                if(vaultTransferBusy)AlertDialog(modifier=Modifier.galleryEntrance(duration=280),onDismissRequest={},title={Text("Encrypting media")},text={LinearProgressIndicator(Modifier.fillMaxWidth())},confirmButton={})
                vaultTarget?.let{target->
                    VaultActionSheet(onDismiss={vaultTarget=null},onMove={vaultTarget=null;transferVault(listOf(target),true,true)},onCopy={vaultTarget=null;transferVault(listOf(target),false,true)})
                }

                tempTarget?.let{target->
                    val choices=TemporaryDuration.presets
                    TemporaryActionSheet(choices=choices,selected=tempDuration,onSelect={tempDuration=it},remaining=deadlines[target.key]?.let{durationLabel(it-clock)},marked=target.key in temporary,onDismiss={tempTarget=null},onConfirm={duration->val deadline=TemporaryDuration.deadline(duration,System.currentTimeMillis());if(deadline!=null){temporary=temporary+target.key;deadlines=deadlines+(target.key to deadline);saveTemporary();tempTarget=null;notice="Temporary timer set"}else notice="Invalid duration"},onRemove={temporary=temporary-target.key;deadlines=deadlines-target.key;saveTemporary();tempTarget=null;notice="Temporary mark removed"})
                }
            }
            }
            if(viewer.isNotEmpty())return@GalleryExpressiveTheme
            if(batchMove.isNotEmpty()){
                val batch=batchMove
                CollectionMoveSheet(batch,media,onDismiss={batchMove=emptyList()},onMove={destination->batchMove=emptyList();moveFolderMedia(batch,destination)})
            }
            singleMediaTarget?.let{item->
                val action=singleMediaAction
                val dismiss={singleMediaTarget=null;singleMediaAction=""}
                if(action=="move")CollectionMoveSheet(listOf(item),media,onDismiss=dismiss,onMove={dest->dismiss();moveFolderMedia(listOf(item),dest)})
                else{
                    val sheet=when(action){"restore"->MediaSheetAction.Restore;"delete"->MediaSheetAction.Delete;else->MediaSheetAction.Trash}
                    MediaActionSheet(action=sheet,count=1,onDismiss=dismiss,onConfirm={dismiss();changeMedia(listOf(item),action,successMessage=when(action){"restore"->"Restored from Trash";"delete"->"Permanently deleted";else->"Moved to Trash"})})
                }
            }
            collectionTarget?.let{tile->
                val name=tile.title
                val batch=when{
                    tile.key=="favorites"->media.filter{!it.screenshot&&it.key in favorites}
                    tile.key.startsWith("folder:")->media.filter{it.folderKey==tile.key.substringAfter(':')}
                    tile.key.startsWith("custom:")->media.filter{it.key in albums[name].orEmpty()}
                    tile.key.startsWith("smart:")->screenshots.filter{it.key in smart[name].orEmpty()}
                    tile.key.startsWith("tag:")->screenshots.filter{it.key in tags[name].orEmpty()}
                    else->emptyList()
                }
                val actualFolder=tile.key.startsWith("folder:")
                val directTrash=GalleryRules.collectionTrashDirect(tile.key)
                fun removeCollection(){
                    when{
                        tile.key=="favorites"->{favorites=favorites-batch.map{it.key}.toSet();repo.putSet("favorites",favorites)}
                        tile.key.startsWith("custom:")->saveAlbums(albums-name)
                        tile.key.startsWith("smart:")->{saveSmart(smart-name);smartOverrides=smartOverrides.filterValues{name !in it};repo.writeMap("smartOverrides",smartOverrides)}
                        tile.key.startsWith("tag:")->{saveTrashTags(trashedTags+(name to tags[name].orEmpty()));saveTags(tags-name)}
                    }
                    collectionTarget=null
                }
                val dismiss={collectionTarget=null}
                when(collectionAction){
                    "select"->LaunchedEffect(tile.key){collectionTarget=null;open(if(actualFolder)"Folder:"+tile.key.substringAfter(':') else tile.route);selecting=true;selected=batch.map{it.key}.toSet()}
                    "rename"->CollectionRenameSheet(collectionName,{collectionName=it},onDismiss=dismiss,valid=collectionName.trim().isNotEmpty()&&collectionName.trim().length<=60&&collectionName.trim()!=name&&when{tile.key.startsWith("custom:")->collectionName.trim() !in albums;tile.key.startsWith("smart:")->collectionName.trim() !in smart;tile.key.startsWith("tag:")->collectionName.trim() !in tags;else->false},onConfirm={
                        val newName=collectionName.trim()
                        when{
                            tile.key.startsWith("custom:")->saveAlbums((albums-name)+(newName to albums[name].orEmpty()))
                            tile.key.startsWith("smart:")->{saveSmart((smart-name)+(newName to smart[name].orEmpty()));smartOverrides=smartOverrides+batch.associate{it.key to setOf(newName)};repo.writeMap("smartOverrides",smartOverrides)}
                            tile.key.startsWith("tag:")->saveTags((tags-name)+(newName to tags[name].orEmpty()))
                        }
                        val newKey=tile.key.substringBefore(':')+":"+newName
                        val newRoute=tile.route.substringBefore(':')+":"+newName
                        layoutOverrides[tile.route]?.let{persistLayouts((layoutOverrides-tile.route)+(newRoute to it))}
                        coverChoices[tile.key]?.let{coverChoices=(coverChoices-tile.key)+(newKey to it);repo.writeMap("collectionCovers",coverChoices)}
                        collectionTarget=null
                    })
                    "cover"->CollectionCoverSheet(batch,onDismiss=dismiss,onChoose={item->coverChoices=coverChoices+(tile.key to setOf(item.key));repo.writeMap("collectionCovers",coverChoices);collectionTarget=null})
                    "details"->CollectionDetailsSheet(name,batch,if(actualFolder)batch.firstOrNull()?.folderPath else null,onDismiss=dismiss)
                    "move"->CollectionMoveSheet(batch,media,onDismiss=dismiss,onMove={destination->
                        collectionTarget=null
                        moveFolderMedia(batch,destination)
                    })
                    else->if(directTrash)MediaActionSheet(action=MediaSheetAction.Trash,count=batch.size,onDismiss=dismiss,
                    titleOverride="Move "+name+" to Trash?",primaryOverride="Move to Trash",
                    descriptionOverride="Move all "+batch.size+" accessible media items in this collection to Trash. You can restore the files from Trash.",
                    onConfirm={collectionTarget=null;changeMedia(batch,"trash",successMessage="Collection media moved to Trash")})
                    else MediaActionSheet(action=MediaSheetAction.Trash,count=maxOf(1,batch.size),onDismiss=dismiss,
                    titleOverride="Move "+name+" to Trash?",
                    primaryOverride=if(tile.key=="favorites")"Clear favorites only" else "Remove collection only",
                    descriptionOverride="Remove this collection without deleting its media, or move all "+batch.size+" media items to Trash as well.",
                    onConfirm={removeCollection()},
                    alternativeLabel=if(batch.isNotEmpty())"Move all "+batch.size+" items to Trash" else null,
                    onAlternative=if(batch.isNotEmpty()){{collectionTarget=null;changeMedia(batch,"trash",successMessage="Collection media moved to Trash"){removeCollection()}}}else null)
                }
            }
            if(smartAssign)AlertDialog(modifier=Modifier.galleryEntrance(duration=280),onDismissRequest={smartAssign=false},title={Text("Move to Smart Collection")},text={Column(Modifier.heightIn(max=280.dp).verticalScroll(rememberScrollState())){OutlinedTextField(smartName,{smartName=it},label={Text("Collection name")},singleLine=true);smart.keys.sorted().forEach{name->TextButton({smartName=name}){Text(name)}}}},confirmButton={TextButton(enabled=smartName.isNotBlank()&&smartName.trim().length<=60,onClick={val name=smartName.trim();val ids=selected.intersect(screenshots.map{it.key}.toSet());saveSmart(smart.mapValues{(_,v)->v-ids}.filterValues{it.isNotEmpty()}+(name to (smart[name].orEmpty()+ids)));smartOverrides=smartOverrides+ids.associateWith{setOf(name)};repo.writeMap("smartOverrides",smartOverrides);smartAssign=false;selecting=false;selected=emptySet();notice="Smart collection updated"}){Text("Save")}},dismissButton={TextButton({smartAssign=false}){Text("Cancel")}})
            if(create.isNotEmpty())AlertDialog(modifier=Modifier.galleryEntrance(duration=280),onDismissRequest={create=""},title={Text("Create "+create)},text={OutlinedTextField(input,{input=it},label={Text("Name")},singleLine=true)},confirmButton={TextButton(enabled=input.isNotBlank()&&input.trim() !in (if(create=="Tag")tags else albums),onClick={val name=input.trim();if(create=="Tag"){saveTags(tags+(name to emptySet()));open("Tag:"+name,"Screenshot Tags")}else{saveAlbums(albums+(name to emptySet()));open("Album:"+name)};create=""}){Text("Create")}},dismissButton={TextButton({create=""}){Text("Cancel")}})
            if(assign.isNotEmpty())AlertDialog(modifier=Modifier.galleryEntrance(duration=280),onDismissRequest={assign="";assignSet=emptySet()},title={Text("Select media")},text={MediaGrid(if(assign.startsWith("Tag:"))screenshots else media,false,assignSet,Modifier.height(360.dp),onClick={item->assignSet=if(item.key in assignSet)assignSet-item.key else assignSet+item.key},onLong={},favorites=favorites)},confirmButton={TextButton({val name=assign.substringAfter(':');if(assign.startsWith("Tag:"))saveTags(tags+(name to (tags[name].orEmpty()+assignSet)))else saveAlbums(albums+(name to (albums[name].orEmpty()+assignSet)));assign="";assignSet=emptySet()}){Text("Add "+assignSet.size)}},dismissButton={TextButton({assign="";assignSet=emptySet()}){Text("Cancel")}})
            if(confirm.isNotEmpty()){
                val action=confirm
                val name=screen.removePrefix("Tag:")
                val chosen=selected.toSet()
                fun moveTag(){saveTrashTags(trashedTags+(name to tags[name].orEmpty()));saveTags(tags-name);screen=backStack.lastOrNull().orEmpty();backStack=ArrayList(backStack.dropLast(1));open("Trash")}
                fun restoreTags(names:Set<String>){val restored=trashedTags.filterKeys{it in names};saveTags(tags+restored.mapValues{(key,value)->tags[key].orEmpty()+value});saveTrashTags(trashedTags-names)}
                val chosenTags=chosen.filter{it.startsWith("tag:")}.map{it.removePrefix("tag:")}.toSet()
                val batch=when(action){
                    "restoreAll","empty"->trash
                    "restoreSelected","deleteSelected"->trash.filter{it.key in chosen}
                    "trashSelected"->visible.filter{it.key in chosen}
                    else->emptyList()
                }
                val tagCount=when(action){
                    "restoreAll","empty"->trashedTags.size
                    "restoreSelected","deleteSelected"->chosenTags.count{it in trashedTags}
                    else->if(action.startsWith("deleteTag:"))1 else 0
                }
                val sheetAction=when(action){
                    "restoreAll","restoreSelected"->MediaSheetAction.Restore
                    "empty","deleteSelected"->MediaSheetAction.Delete
                    else->if(action.startsWith("deleteTag:"))MediaSheetAction.Delete else MediaSheetAction.Trash
                }
                fun completeSelection(){selecting=false;selected=emptySet()}
                if(action=="tag"){
                    MediaActionSheet(action=MediaSheetAction.Trash,count=1,hasTags=true,onDismiss={confirm=""},onConfirm={confirm="";moveTag()},alternativeLabel="Move tag and screenshots",onAlternative={confirm="";changeMedia(visible,"trash"){moveTag()}},primaryOverride="Move tag only",descriptionOverride="Keep the screenshots in Gallery, or move the tag and its screenshots to Trash.")
                }else{
                    MediaActionSheet(action=sheetAction,count=batch.size+tagCount,hasTags=tagCount>0,onDismiss={confirm=""},onConfirm={
                        confirm=""
                        when(action){
                            "restoreAll"->changeMedia(batch,"restore",successMessage="Restored from Trash"){restoreTags(trashedTags.keys);completeSelection()}
                            "empty"->changeMedia(batch,"delete",successMessage="Permanently deleted"){saveTrashTags(emptyMap());completeSelection()}
                            "restoreSelected"->changeMedia(batch,"restore",successMessage="Restored from Trash"){restoreTags(chosenTags);completeSelection()}
                            "deleteSelected"->changeMedia(batch,"delete",successMessage="Permanently deleted"){saveTrashTags(trashedTags-chosenTags);completeSelection()}
                            "trashSelected"->changeMedia(batch,"trash",successMessage="Moved to Trash"){completeSelection()}
                            else->if(action.startsWith("deleteTag:")){saveTrashTags(trashedTags-action.removePrefix("deleteTag:"));completeSelection()}
                        }
                    })
                }
            }
        }
    }
    private fun delayLabel(ms:Long)=when(ms){0L->"Immediately";10000L->"After 10 seconds";30000L->"After 30 seconds";60000L->"After 1 minute";300000L->"After 5 minutes";else->"After 15 minutes"}
}
@Composable private fun Banner(name:String,count:Int,layout:GalleryLayout,onLayout:(GalleryLayout)->Unit,onSearch:()->Unit,onTrash:()->Unit,onDefaultLayout:()->Unit,click:()->Unit){
    Surface(shape=MaterialTheme.shapes.extraLarge,color=galleryTileColor(),contentColor=galleryTileContentColor(),modifier=Modifier.fillMaxWidth().padding(vertical=6.dp)){
        MediaSummaryHeader(name,count,layout,onLayout,onSearch,onTrash,onOpen=click,onDefaultLayout=onDefaultLayout)
    }
}
@Composable private fun Shortcuts(names:List<String>,icons:List<ImageVector>,click:(Int)->Unit){
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){names.forEachIndexed{i,name->val interaction=remember{MutableInteractionSource()};Card(onClick={click(i)},modifier=Modifier.weight(1f).galleryPress(interaction),interactionSource=interaction,shape=MaterialTheme.shapes.large,colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surfaceContainerHigh)){Column(Modifier.fillMaxWidth().padding(vertical=12.dp,horizontal=2.dp),horizontalAlignment=Alignment.CenterHorizontally){Icon(icons[i],null,Modifier.size(23.dp));Spacer(Modifier.height(6.dp));Text(name,style=MaterialTheme.typography.labelMedium,textAlign=androidx.compose.ui.text.style.TextAlign.Center)}}}}
}
@OptIn(ExperimentalFoundationApi::class)
@Composable private fun MediaGrid(media:List<MediaItem>,cards:Boolean,selected:Set<String>,modifier:Modifier=Modifier,onClick:(MediaItem)->Unit,onLong:(MediaItem)->Unit,favorites:Set<String>,trash:Boolean=false,layout:GalleryLayout=if(cards)GalleryLayout.Cards else GalleryLayout.Grid,dateSections:Boolean=false,deadlines:Map<String,Long> = emptyMap(),now:Long=System.currentTimeMillis(),onFavorite:((MediaItem)->Unit)?=null,selectionMode:Boolean=false,selectionPadding:Dp=0.dp,onMediaAction:((MediaItem,String)->Unit)?=null,itemFades:Boolean=true){
    val gridState=rememberLazyGridState()
    val sections=remember(media,dateSections){if(dateSections)media.groupBy{dayOf(it)}.entries.sortedWith(compareByDescending<Map.Entry<LocalDate?,List<MediaItem>>>{it.key!=null}.thenByDescending{it.key}).map{it.key to it.value} else listOf(null to media)}
    if(media.isEmpty()){Box(modifier.fillMaxWidth().heightIn(min=100.dp),contentAlignment=Alignment.Center){Text("No media")};return}
    LazyVerticalGrid(columns=GridCells.Fixed(layout.columns),state=gridState,modifier=modifier.clipToBounds(),verticalArrangement=Arrangement.spacedBy(5.dp),horizontalArrangement=Arrangement.spacedBy(5.dp),contentPadding=PaddingValues(top=10.dp,bottom=10.dp+selectionPadding)){
        sections.forEach{(day,group)->
            if(dateSections)item(key="date:"+day,span={GridItemSpan(maxLineSpan)}){Text(dateTitle(day),Modifier.padding(top=10.dp,bottom=4.dp),style=MaterialTheme.typography.titleMedium)}
            itemsIndexed(group,key={_,item->item.key}){index,item->
                val interaction=remember{MutableInteractionSource()}
                val waveDelay=0 // Avoid repeated staggered fades during ordinary lazy scrolling.
                val placement=Modifier.animateItem(fadeInSpec=if(itemFades)tween(180,delayMillis=waveDelay,easing=GalleryMotion.Ease)else null,placementSpec=spring(stiffness=Spring.StiffnessMediumLow),fadeOutSpec=if(itemFades)tween(210,delayMillis=waveDelay,easing=GalleryMotion.ExitEase)else null)
                val selectedNow=item.key in selected
                Card(placement.galleryPress(interaction,pressedScale=.975f).combinedClickable(interactionSource=interaction,indication=LocalIndication.current,onClick={onClick(item)},onLongClick={onLong(item)})){
                    val metadata:@Composable ()->Unit={
                        Text(item.name,maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.labelMedium)
                        if(trash&&item.expiry>0)Text(durationLabel(item.expiry*1000-System.currentTimeMillis()),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                        deadlines[item.key]?.let{until->Text(durationLabel(until-now),style=MaterialTheme.typography.labelSmall,color=if(until<=now)MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)}
                    }
                    val thumbnail:@Composable (Modifier)->Unit={m->
                        Box(m){
                            MediaThumbnail(item,Modifier.fillMaxSize())
                            if(item.video)Icon(Icons.Default.PlayCircle,null,Modifier.align(Alignment.Center),tint=Color.White)
                            if(onFavorite!=null&&!trash)FavoriteThumbnailButton(visible=!selectionMode,checked=item.key in favorites,onToggle={onFavorite(item)},modifier=Modifier.align(Alignment.BottomEnd))
                            else AnimatedMediaBadge(item.key in favorites,Icons.Default.Favorite,Color.White,Modifier.align(Alignment.BottomEnd).padding(6.dp))
                            SelectionBadge(selectedNow,trash,Modifier.fillMaxSize())
                            if(!selectionMode&&onMediaAction!=null)MediaItemOverflow(trash,Modifier.align(Alignment.TopEnd)){action->onMediaAction(item,action)}
                        }
                    }
                    if(layout==GalleryLayout.List){
                        Row(Modifier.fillMaxWidth().padding(8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                            thumbnail(Modifier.size(76.dp));Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){metadata()}
                        }
                    }else{
                        thumbnail(Modifier.fillMaxWidth().aspectRatio(if(layout==GalleryLayout.Cards)1.15f else 1f))
                        if(trash||layout==GalleryLayout.Cards||item.key in deadlines)Column(Modifier.fillMaxWidth().padding(horizontal=8.dp,vertical=6.dp),verticalArrangement=Arrangement.spacedBy(2.dp)){metadata()}
                    }
                }
            }
        }
    }
}

@Composable private fun MediaItemOverflow(trash:Boolean,modifier:Modifier=Modifier,onAction:(String)->Unit){
    var expanded by remember{mutableStateOf(false)}
    Box(modifier){
        IconButton({expanded=true},modifier=Modifier.size(40.dp)){
            Surface(color=Color.Black.copy(alpha=.58f),shape=MaterialTheme.shapes.extraLarge,modifier=Modifier.size(28.dp)){
                Box(contentAlignment=Alignment.Center){Icon(Icons.Default.MoreVert,"Media options",tint=Color.White,modifier=Modifier.size(20.dp))}
            }
        }
        DropdownMenu(expanded,{expanded=false}){
            if(trash){
                DropdownMenuItem(text={Text("Restore")},leadingIcon={Icon(Icons.Default.Restore,null)},onClick={expanded=false;onAction("restore")})
                DropdownMenuItem(text={Text("Delete permanently")},leadingIcon={Icon(Icons.Default.DeleteForever,null)},onClick={expanded=false;onAction("delete")})
            }else{
                DropdownMenuItem(text={Text("Move to another folder")},leadingIcon={Icon(Icons.Default.DriveFileMove,null)},onClick={expanded=false;onAction("move")})
                DropdownMenuItem(text={Text("Move to Trash")},leadingIcon={Icon(Icons.Default.DeleteOutline,null)},onClick={expanded=false;onAction("trash")})
            }
        }
    }
}

@Composable internal fun ViewerAction(icon:ImageVector,label:String,onClick:()->Unit,modifier:Modifier=Modifier,enabled:Boolean=true,active:Boolean=false,destructive:Boolean=false,accent:Boolean=false){
    val interaction=remember{MutableInteractionSource()}
    val foreground=if(accent)galleryTileContentColor() else MaterialTheme.colorScheme.onSurface
    val tint=if(!enabled)foreground.copy(alpha=.38f) else if(active)MaterialTheme.colorScheme.onPrimaryContainer else if(destructive&&!accent)MaterialTheme.colorScheme.error else foreground
    Column(modifier.heightIn(min=76.dp).galleryPress(interaction,enabled,.92f).clickable(enabled=enabled,role=Role.Button,interactionSource=interaction,indication=LocalIndication.current,onClick=onClick).padding(vertical=8.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
        Surface(shape=MaterialTheme.shapes.extraLarge,color=if(active)MaterialTheme.colorScheme.primaryContainer else Color.Transparent,modifier=Modifier.size(width=44.dp,height=36.dp)){
            Box(contentAlignment=Alignment.Center){Icon(icon,null,Modifier.size(23.dp),tint=tint)}
        }
        Text(label,style=MaterialTheme.typography.labelSmall,maxLines=1,color=tint)
    }
}

@Composable private fun GalleryNotice(message:String){
    var last by remember{mutableStateOf(message)}
    SideEffect{if(message.isNotBlank())last=message}
    AnimatedVisibility(visible=message.isNotBlank(),enter=fadeIn(tween(GalleryMotion.Feedback))+slideInVertically(tween(260,easing=GalleryMotion.Ease)){it/2},exit=fadeOut(tween(GalleryMotion.Feedback))+slideOutVertically(tween(220)){it/2}){
        Surface(shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.inverseSurface,shadowElevation=4.dp,modifier=Modifier.widthIn(max=480.dp).padding(8.dp)){
            Text(message.ifBlank{last},Modifier.padding(horizontal=18.dp,vertical=12.dp),color=MaterialTheme.colorScheme.inverseOnSurface)
        }
    }
}

@Composable private fun AnimatedMediaBadge(visible:Boolean,icon:ImageVector,tint:Color,modifier:Modifier=Modifier){
    AnimatedVisibility(visible=visible,modifier=modifier,enter=scaleIn(tween(200,easing=GalleryMotion.Ease))+fadeIn(),exit=scaleOut(tween(140))+fadeOut()){Icon(icon,null,tint=tint)}
}
