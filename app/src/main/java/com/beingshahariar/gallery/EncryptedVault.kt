package com.beingshahariar.gallery

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.provider.MediaStore
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.*
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class VaultPhoto(val name: String, val mime: String, val bytes: ByteArray)
class EncryptedVault(private val context: Context) {
    private val folder = File(context.noBackupFilesDir, "vault").apply { mkdirs() }
    private val maxBytes = 25 * 1024 * 1024
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val alias = "gallery_vault_v1"
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setUserAuthenticationParameters(300,KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL)
            .build())
        return generator.generateKey()
    }
    fun ids() = folder.listFiles()?.filter { it.extension=="enc" }?.sortedByDescending { it.lastModified() }?.map{it.nameWithoutExtension}.orEmpty()
    private fun file(id:String):File { require(runCatching{UUID.fromString(id)}.isSuccess);return File(folder,id+".enc") }
    suspend fun import(item:MediaItem) = withContext(Dispatchers.IO) {
        require(!item.video) { "Video vault is not supported yet" }
        val out=ByteArrayOutputStream()
        context.contentResolver.openInputStream(item.uri)?.use { stream ->
            val buffer=ByteArray(65536)
            while(true){val n=stream.read(buffer);if(n<0)break;require(out.size()+n<=maxBytes){"Image exceeds 25 MB"};out.write(buffer,0,n)}
        } ?: error("Unable to open image")
        val data=out.toByteArray()
        require(data.isNotEmpty())
        val body=ByteArrayOutputStream()
        DataOutputStream(body).use{it.writeUTF(item.name);it.writeUTF(context.contentResolver.getType(item.uri)?:"image/jpeg");it.writeInt(data.size);it.write(data)}
        val cipher=Cipher.getInstance("AES/GCM/NoPadding").apply{init(Cipher.ENCRYPT_MODE,key())}
        val encrypted=cipher.doFinal(body.toByteArray())
        val id=UUID.randomUUID().toString()
        val temp=File(folder,id+".tmp")
        try {
            FileOutputStream(temp).use{it.write(cipher.iv);it.write(encrypted);it.fd.sync()}
            require(temp.renameTo(file(id))){"Could not save encrypted image"}
        } finally {temp.delete();data.fill(0)}
        id
    }
    suspend fun read(id:String):VaultPhoto=withContext(Dispatchers.IO){
        val f=file(id)
        require(f.length() in 29L..(maxBytes.toLong()+150000L))
        val bytes=f.readBytes()
        val cipher=Cipher.getInstance("AES/GCM/NoPadding").apply{init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,bytes.copyOfRange(0,12)))}
        val plain=cipher.doFinal(bytes.copyOfRange(12,bytes.size))
        try{
            DataInputStream(ByteArrayInputStream(plain)).use{val name=it.readUTF();val mime=it.readUTF();val n=it.readInt();require(n in 1..maxBytes);val data=ByteArray(n);it.readFully(data);VaultPhoto(name,mime,data)}
        }finally{plain.fill(0)}
    }
    suspend fun export(id:String)=withContext(Dispatchers.IO){
        val p=read(id)
        try{
            val values=ContentValues().apply{put(MediaStore.Images.Media.DISPLAY_NAME,p.name);put(MediaStore.Images.Media.MIME_TYPE,p.mime);put(MediaStore.Images.Media.RELATIVE_PATH,"Pictures/Gallery");put(MediaStore.Images.Media.IS_PENDING,1)}
            val resolver=context.contentResolver
            val uri=resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),values)?:error("Unable to create image")
            try{resolver.openOutputStream(uri)?.use{it.write(p.bytes)}?:error("Unable to write image");resolver.update(uri,ContentValues().apply{put(MediaStore.Images.Media.IS_PENDING,0)},null,null)}catch(e:Exception){resolver.delete(uri,null,null);throw e}
        }finally{p.bytes.fill(0)}
    }
    suspend fun delete(id:String)=withContext(Dispatchers.IO){require(file(id).delete()){"Unable to delete encrypted copy"}}
}
@Composable fun VaultScreen(vault:EncryptedVault, media:List<MediaItem>,onNotice:(String)->Unit,onExport:()->Unit){
    var ids by remember{mutableStateOf(vault.ids())}
    var choosing by remember{mutableStateOf(false)}
    var chosen by remember{mutableStateOf<Set<String>>(emptySet())}
    var viewing by remember{mutableStateOf("")}
    var deleting by remember{mutableStateOf("")}
    var photo by remember{mutableStateOf<Bitmap?>(null)}
    var title by remember{mutableStateOf("")}
    var busy by remember{mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    fun error(e:Exception){onNotice(e.localizedMessage?:"Vault operation failed. Unlock again if authentication has expired.")}
    LaunchedEffect(viewing){
        photo=null;title=""
        if(viewing.isNotBlank())try{
            val p=vault.read(viewing)
            try{
                title=p.name
                photo=withContext(Dispatchers.Default){val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true};BitmapFactory.decodeByteArray(p.bytes,0,p.bytes.size,bounds);var sample=1;while(maxOf(bounds.outWidth,bounds.outHeight)/sample>2048)sample*=2;BitmapFactory.decodeByteArray(p.bytes,0,p.bytes.size,BitmapFactory.Options().apply{inSampleSize=sample})}
            }finally{p.bytes.fill(0)}
        }catch(e:kotlinx.coroutines.CancellationException){throw e}catch(e:Exception){error(e)}
    }
    Column(Modifier.fillMaxSize().padding(8.dp)){
        Text("Encrypted on this device",style=MaterialTheme.typography.titleLarge)
        Text("Imports are private encrypted copies. Originals stay in Gallery until you explicitly move them to Trash. Images up to 25 MB; videos are not supported yet.",Modifier.padding(vertical=8.dp))
        Button({choosing=true;chosen=emptySet()},enabled=!busy){Text("Copy images to vault")}
        if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
        LazyColumn(Modifier.weight(1f)){
            items(ids,key={it}){id->ListItem(headlineContent={Text("Encrypted image")},supportingContent={Text(id.take(8))},trailingContent={Row{TextButton({viewing=id}){Text("View")};TextButton({deleting=id},enabled=!busy){Text("Delete")}}})}
        }
    }
    if(choosing)AlertDialog(onDismissRequest={choosing=false},title={Text("Copy to Private Vault")},text={LazyColumn(Modifier.heightIn(max=320.dp)){items(media,key={it.key}){item->ListItem(headlineContent={Text(item.name)},trailingContent={Checkbox(item.key in chosen,{v->chosen=if(v)chosen+item.key else chosen-item.key})})}}},confirmButton={TextButton(enabled=chosen.isNotEmpty(),onClick={val batch=media.filter{it.key in chosen};choosing=false;busy=true;scope.launch{var count=0;try{for(item in batch){vault.import(item);count++};onNotice(count.toString()+" encrypted copies saved")}catch(e:kotlinx.coroutines.CancellationException){throw e}catch(e:Exception){error(e)}finally{ids=vault.ids();busy=false}}}){Text("Copy")}},dismissButton={TextButton({choosing=false}){Text("Cancel")}})
    if(viewing.isNotBlank())AlertDialog(onDismissRequest={viewing=""},title={Text(title.ifBlank{"Encrypted image"})},text={val bitmap=photo;if(bitmap!=null)Image(bitmap.asImageBitmap(),title,Modifier.fillMaxWidth().heightIn(max=360.dp),contentScale=ContentScale.Fit)else Text("Decrypting image…")},confirmButton={TextButton(enabled=!busy&&photo!=null,onClick={val id=viewing;busy=true;scope.launch{try{vault.export(id);onExport();onNotice("Public copy exported")}catch(e:kotlinx.coroutines.CancellationException){throw e}catch(e:Exception){error(e)}finally{busy=false}}}){Text("Export copy")}},dismissButton={TextButton({viewing=""}){Text("Close")}})
    if(deleting.isNotBlank())AlertDialog(onDismissRequest={deleting=""},title={Text("Permanently delete encrypted copy?")},text={Text("This cannot be undone. Public originals are not affected.")},confirmButton={TextButton({val id=deleting;deleting="";scope.launch{try{vault.delete(id);ids=vault.ids()}catch(e:kotlinx.coroutines.CancellationException){throw e}catch(e:Exception){error(e)}}}){Text("Delete")}},dismissButton={TextButton({deleting=""}){Text("Cancel")}})
}
