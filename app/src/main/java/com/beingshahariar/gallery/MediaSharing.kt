package com.beingshahariar.gallery

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri

internal fun shareMedia(context:Context,uris:List<Uri>,mimeTypes:List<String>){
    val attachments=ArrayList(uris.distinct())
    require(attachments.isNotEmpty()){"No media selected"}
    val intent=Intent(if(attachments.size==1)Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE)
        .setType(GalleryRules.shareMime(mimeTypes))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    if(attachments.size==1)intent.putExtra(Intent.EXTRA_STREAM,attachments.first())
    else intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM,attachments)
    intent.clipData=ClipData.newUri(context.contentResolver,"Gallery media",attachments.first()).apply{
        attachments.drop(1).forEach{addItem(ClipData.Item(it))}
    }
    context.startActivity(Intent.createChooser(intent,"Share media"))
}
