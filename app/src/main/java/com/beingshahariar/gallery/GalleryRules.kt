package com.beingshahariar.gallery

data class VisualLabel(val name: String, val confidence: Float)

object GalleryRules {
    val tabs = listOf("Photos", "Albums", "SnapKit", "Settings")
    val photoFilters=listOf("All","All Photos","Screenshots","Videos","Favorites")
    fun photoFilterDirection(from:String,to:String):Int {
        val a=photoFilters.indexOf(from);val b=photoFilters.indexOf(to)
        return if(a<0||b<0)0 else b.compareTo(a)
    }
    fun photoFilterMatches(filter:String,video:Boolean,screenshot:Boolean,favorite:Boolean):Boolean=when(filter){
        "All Photos"->!video&&!screenshot
        "Screenshots"->screenshot&&!video
        "Videos"->video
        "Favorites"->favorite&&!screenshot
        else->true
    }
    /** Resolve direction from actual transition endpoints, including rapid/non-adjacent tab changes. */
    fun tabDirection(from:String,to:String):Int? {
        val a=tabs.indexOf(from); val b=tabs.indexOf(to)
        return if(a<0||b<0)null else b.compareTo(a)
    }
    /** Store detail history only; root tabs remain managed by the caller. */
    fun pushRoute(history:List<String>,current:String,requestedParent:String,target:String):List<String>{
        val parent=current.ifBlank{requestedParent}
        if(parent.isBlank()||parent==target||parent in tabs||history.lastOrNull()==parent)return history
        return history+parent
    }
    /** Physical folders and SnapKit smart folders use one reversible media-trash action. */
    fun collectionTrashDirect(key:String):Boolean = key.startsWith("folder:")||key.startsWith("smart:")
    fun shareMime(types:List<String>):String {
        val categories=types.map{it.substringBefore('/')}.toSet()
        return when(categories){setOf("image")->"image/*";setOf("video")->"video/*";else->"*/*"}
    }
    fun layoutChoice(default:String,overrides:Map<String,String>,page:String):String = overrides[page]?:default
    val delays = listOf(0L, 10000L, 30000L, 60000L, 300000L, 900000L)
    fun shouldLock(enabled: Boolean, elapsed: Long, delay: Long) = enabled && elapsed >= delay
    private val categories = linkedMapOf(
        "Computer Networking" to listOf("subnet","router","ospf","ip address","routing","tcp","packet tracer","network topology","dhcp","dns"),
        "Programming" to listOf("function","class","import","compiler","exception","github","commit","python","kotlin","javascript","public static","syntax"),
        "Travel Bookings" to listOf("boarding pass","flight number","booking reference","departure","arrival","gate","seat number"),
        "Payments" to listOf("payment","transaction","invoice","receipt","amount paid","balance","bkash","nagad","transfer","total amount","টাকা"),
        "Study" to listOf("lecture","assignment","exam","chapter","university","question","semester","course","formula","exercise","definition","marks","পরীক্ষা"),
        "Shopping" to listOf("shopping","cart","order","delivery","checkout","product","discount","shipping","add to cart"),
        "Conversations" to listOf("chat","message","reply","conversation","whatsapp","messenger","telegram","seen","typing","send message"),
        "Maps & Places" to listOf("directions","route","destination","traffic","google maps","nearby","distance"),
        "App & Settings" to listOf("settings","permissions","notification","battery","storage","bluetooth","privacy","update","version","enable","disable"),
        "Social Media" to listOf("followers","following","likes","comments","subscribe","reels","instagram","facebook","youtube","share post")
    )
    private val strongPhrases = mapOf("Computer Networking" to listOf("packet tracer","network topology","ip address","ospf"), "Programming" to listOf("public static","stack trace","compile error"), "Travel Bookings" to listOf("boarding pass","booking reference"), "Payments" to listOf("transaction id","payment successful","amount paid"), "Shopping" to listOf("add to cart","order confirmed"), "Maps & Places" to listOf("google maps","get directions"))
    fun classify(text: String): String? = classify(text, emptyList())
    fun classify(text: String, visual: List<VisualLabel>): String? {
        val s = text.lowercase()
        val ranked = categories.map { (category, words) ->
            val count = words.count { token -> Regex("(?<![\\p{L}\\p{N}])"+Regex.escape(token)+"(?![\\p{L}\\p{N}])").containsMatchIn(s) }
            val strong = strongPhrases[category].orEmpty().any { it in s }
            category to (count + if(strong) 2 else 0)
        }.sortedByDescending { it.second }
        val first=ranked.first()
        if(first.second>=2 && (ranked.size<2 || first.second>ranked[1].second)) return first.first
        val visualGroups=linkedMapOf(
            "Documents & Notes" to listOf("document","paper","book","text","notebook","handwriting"),
            "Screens & Interfaces" to listOf("screenshot","screen","computer","software","web page","mobile phone","monitor","laptop","keyboard"),
            "Food & Drinks" to listOf("food","meal","dish","cuisine","drink","fruit","dessert","coffee","restaurant"),
            "People" to listOf("person","people","selfie","face","portrait","human"),
            "Nature & Outdoors" to listOf("nature","landscape","sky","tree","mountain","flower","beach","plant","water"),
            "Animals" to listOf("animal","dog","cat","bird","pet"),
            "Shopping & Products" to listOf("product","clothing","shoe","bag","fashion","watch","jewelry"),
            "Maps & Places" to listOf("map","road","city","building","architecture"),
            "Art & Graphics" to listOf("art","drawing","illustration","cartoon","poster","graphic","painting")
        )
        val labels=visual.filter{it.confidence>=.68f}.sortedByDescending{it.confidence}
        for(l in labels){
            val normalized=l.name.lowercase().trim()
            val group=visualGroups.entries.firstOrNull{(_,words)->words.any{w->normalized==w||normalized.split(" ").contains(w)}}
            if(group!=null)return group.key
        }
        val words=Regex("[\\p{L}\\p{N}]{2,}").findAll(s).count()
        if(words>=8 && text.lines().count{it.isNotBlank()}>=3)return "Text & Documents"
        val specific=labels.firstOrNull{it.confidence>=.85f && it.name.length in 3..30 && it.name.lowercase() !in setOf("image","photograph","photo","product","fun","font","design","color","object","rectangle","circle","pattern","material","technology")}
        return specific?.name?.trim()?.replaceFirstChar{it.uppercase()}
    }
}
