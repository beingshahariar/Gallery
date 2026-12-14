package com.beingshahariar.gallery

internal object TemporaryDuration {
    enum class Unit(val label:String,val millis:Long){
        Seconds("Seconds",1000L), Minutes("Minutes",60000L), Hours("Hours",3600000L), Days("Days",86400000L), Years("Years",31536000000L)
    }
    val presets=listOf("30 minutes" to 1800000L,"1 hour" to 3600000L,"6 hours" to 21600000L,"1 day" to 86400000L,"3 days" to 259200000L,"7 days" to 604800000L,"15 days" to 1296000000L,"30 days" to 2592000000L)
    fun deadline(duration:Long,now:Long):Long?=if(duration>0&&now>=0&&duration<=Long.MAX_VALUE-now)now+duration else null
    fun parse(amount:String,unit:Unit,now:Long):Long? {
        val n=amount.toLongOrNull()?.takeIf{it>0}?:return null
        if(n>Long.MAX_VALUE/unit.millis)return null
        val ms=n*unit.millis
        return ms.takeIf{deadline(it,now)!=null}
    }
}
