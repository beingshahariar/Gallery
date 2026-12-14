package com.beingshahariar.gallery

import android.content.ContentValues
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.NonCancellable
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.provider.MediaStore
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.*
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.MessageDigest
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class VaultPhoto(val name:String,val mime:String,val bytes:ByteArray)
private data class VaultMetadata(val name:String,val mime:String,val date:Long=0L)
internal data class VaultDatedItem(val id:String,val date:Long)
class EncryptedVault(private val context:Context){
    private val folder=File(context.noBackupFilesDir,"vault").apply{mkdirs()}
    private val trashStore=VaultTrashStore(folder)
    private val maxImageBytes=64L*1024*1024
    // Read existing imports up to the former limit; limit only new imports.
    private val maxBytes=4L*1024*1024*1024
    private val previewMutex=Mutex()
    companion object { const val VIDEO_IMPORT_LIMIT=512L*1024*1024 }
    private val blockSize=256*1024
    private val magic=0x47563032
    @Synchronized private fun key():SecretKey{
        val ks=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        val alias="gallery_vault_v1"
        (ks.getKey(alias,null) as? SecretKey)?.let{return it}
        check(ids().isEmpty()&&trashStore.trashIds().isEmpty()){ "Vault key unavailable. Existing encrypted files have not been modified." }
        val generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore")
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
    fun ids()=trashStore.activeIds()
    fun trashIds()=trashStore.trashIds()
    private fun file(id:String)=trashStore.readableFile(id)
    suspend fun moveToTrash(id:String)=withContext(Dispatchers.IO){trashStore.moveToTrash(id)}
    suspend fun restoreFromTrash(id:String)=withContext(Dispatchers.IO){trashStore.restore(id)}
    suspend fun deleteFromTrash(id:String)=withContext(Dispatchers.IO){trashStore.deleteTrashed(id)}
    private fun aad(id:String,index:Long)=ByteBuffer.allocate(24).putLong(UUID.fromString(id).mostSignificantBits).putLong(UUID.fromString(id).leastSignificantBits).putLong(index).array()
    private fun writeBlock(out:DataOutputStream,key:SecretKey,id:String,index:Long,plain:ByteArray,length:Int){
        val cipher=Cipher.getInstance("AES/GCM/NoPadding").apply{init(Cipher.ENCRYPT_MODE,key);updateAAD(aad(id,index))}
        val encrypted=cipher.doFinal(plain,0,length)
        check(cipher.iv.size==12)
        out.writeInt(encrypted.size);out.write(cipher.iv);out.write(encrypted)
    }
    private fun readBlock(input:DataInput,key:SecretKey,id:String,index:Long):ByteArray{
        val size=input.readInt()
        require(size in 16..(blockSize+16)){"Invalid encrypted record"}
        val iv=ByteArray(12);input.readFully(iv)
        val cipherText=ByteArray(size);input.readFully(cipherText)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding").apply{init(Cipher.DECRYPT_MODE,key,GCMParameterSpec(128,iv));updateAAD(aad(id,index))}
        return cipher.doFinal(cipherText)
    }
    private fun metadata(bytes:ByteArray):VaultMetadata=DataInputStream(ByteArrayInputStream(bytes)).use{
        val name=it.readUTF();val mime=it.readUTF()
        require(name.isNotBlank()&&(mime.startsWith("image/")||mime.startsWith("video/"))){"Invalid encrypted metadata"}
        // Old authenticated headers end after the MIME type.
        val date=when(it.available()){0->0L;8->it.readLong();else->error("Invalid encrypted metadata")}
        require(date>=0&&it.read()==-1){"Invalid encrypted metadata"}
        VaultMetadata(name,mime,date)
    }
    private suspend fun decode(source:File,id:String,sink:OutputStream):VaultMetadata{
        require(source.length() in 29L..(maxBytes+2L*1024*1024)){"Invalid encrypted file size"}
        val secret=key()
        DataInputStream(BufferedInputStream(FileInputStream(source))).use{input->
            if(input.readInt()==magic){
                val header=readBlock(input,secret,id,0)
                val meta=try{metadata(header)}finally{header.fill(0)}
                var index=1L;var total=0L
                while(true){
                    currentCoroutineContext().ensureActive()
                    val block=readBlock(input,secret,id,index++)
                    try{
                        if(block.isEmpty()){
                            check(total>0&&input.read()==-1){"Incomplete or modified encrypted file"}
                            return meta
                        }
                        total+=block.size
                        check(total<=if(meta.mime.startsWith("video/"))maxBytes else maxImageBytes){"Media exceeds vault limit"}
                        sink.write(block)
                    }finally{block.fill(0)}
                }
            }
        }
        // Preserve files already encrypted by Gallery v1.0.0.
        require(source.length()<=27L*1024*1024){"Invalid legacy vault file"}
        val bytes=source.readBytes()
        val cipher=Cipher.getInstance("AES/GCM/NoPadding").apply{init(Cipher.DECRYPT_MODE,secret,GCMParameterSpec(128,bytes.copyOfRange(0,12)))}
        val plain=cipher.doFinal(bytes,12,bytes.size-12)
        try{
            DataInputStream(ByteArrayInputStream(plain)).use{input->
                val name=input.readUTF();val mime=input.readUTF();val length=input.readInt()
                require(name.isNotBlank()&&mime.startsWith("image/")&&length>0&&length==input.available()){"Invalid legacy image"}
                val buffer=ByteArray(blockSize)
                try{while(true){currentCoroutineContext().ensureActive();val n=input.read(buffer);if(n<0)break;sink.write(buffer,0,n)}}finally{buffer.fill(0)}
                return VaultMetadata(name,mime)
            }
        }finally{plain.fill(0)}
    }
    suspend fun import(item:MediaItem):String=withContext(Dispatchers.IO){
        val prefix=if(item.video)"video/" else "image/"
        val mime=context.contentResolver.getType(item.uri)?.takeIf{it.startsWith(prefix)}?:if(item.video)"video/mp4" else "image/jpeg"
        val limit=if(item.video)VIDEO_IMPORT_LIMIT else maxImageBytes
        val name=item.name.substringAfterLast('/').substringAfterLast('\\').take(240).ifBlank{"Image"}
        val id=UUID.randomUUID().toString()
        val temp=File(folder,id+".tmp")
        val secret=key()
        val originalDigest=MessageDigest.getInstance("SHA-256")
        val header=ByteArrayOutputStream().also{DataOutputStream(it).use{d->d.writeUTF(name);d.writeUTF(mime);d.writeLong(item.date.coerceAtLeast(0L))}}.toByteArray()
        var total=0L
        try{
            FileOutputStream(temp).use{fileOut->
                val out=DataOutputStream(BufferedOutputStream(fileOut))
                out.writeInt(magic);writeBlock(out,secret,id,0,header,header.size)
                var index=1L
                context.contentResolver.openInputStream(item.uri)?.use{source->
                    val buffer=ByteArray(blockSize)
                    try{
                        while(true){
                            currentCoroutineContext().ensureActive()
                            val n=source.read(buffer)
                            if(n<0)break
                            if(n==0)continue
                            total+=n
                            require(total<=limit){if(item.video)"Video exceeds 512 MB; original is kept" else "Image exceeds 64 MB; original is kept"}
                            originalDigest.update(buffer,0,n)
                            writeBlock(out,secret,id,index++,buffer,n)
                        }
                    }finally{buffer.fill(0)}
                }?:error("Unable to open original image")
                check(total>0){"Empty image"}
                writeBlock(out,secret,id,index,ByteArray(0),0)
                out.flush();fileOut.fd.sync()
            }
            val verifiedDigest=MessageDigest.getInstance("SHA-256")
            val sink=object:OutputStream(){
                override fun write(b:Int){verifiedDigest.update(b.toByte())}
                override fun write(b:ByteArray,off:Int,len:Int){verifiedDigest.update(b,off,len)}
            }
            val verified=decode(temp,id,sink)
            check(verified.name==name&&verified.mime==mime&&verified.date==item.date.coerceAtLeast(0L)&&MessageDigest.isEqual(originalDigest.digest(),verifiedDigest.digest())){"Encrypted media verification failed; original is kept"}
            currentCoroutineContext().ensureActive()
            check(!trashStore.activeFile(id).exists()&&!trashStore.trashFile(id).exists()&&temp.renameTo(trashStore.activeFile(id))){"Could not commit encrypted image"}
            id
        }finally{header.fill(0);temp.delete()}
    }
    suspend fun read(id:String):VaultPhoto=withContext(Dispatchers.IO){
        require(!isVideo(id)){"Use secure video streaming"}
        val output=ByteArrayOutputStream()
        val meta=decode(file(id),id,output)
        VaultPhoto(meta.name,meta.mime,output.toByteArray())
    }
    internal fun favoriteIds():Set<String> = context.getSharedPreferences("gallery",Context.MODE_PRIVATE).getStringSet("vaultFavorites",emptySet())?.toSet().orEmpty()
    internal fun saveFavoriteIds(ids:Set<String>){context.getSharedPreferences("gallery",Context.MODE_PRIVATE).edit().putStringSet("vaultFavorites",ids.toSet()).apply()}
    internal fun layoutPreference():GalleryLayout=GalleryLayout.parse(context.getSharedPreferences("gallery",Context.MODE_PRIVATE).getString("vaultLayout","Grid"))
    internal fun saveLayoutPreference(layout:GalleryLayout){context.getSharedPreferences("gallery",Context.MODE_PRIVATE).edit().putString("vaultLayout",layout.name).apply()}
    internal suspend fun datedItems(ids:List<String>):List<VaultDatedItem> = withContext(Dispatchers.IO){
        ids.map { id->
            currentCoroutineContext().ensureActive()
            val source=file(id)
            // Legacy entries have no stored capture date; their import time is the fallback.
            val date=try{
                DataInputStream(BufferedInputStream(FileInputStream(source))).use{input->
                    if(input.readInt()==magic){
                        val bytes=readBlock(input,key(),id,0)
                        try{metadata(bytes).date}finally{bytes.fill(0)}
                    }else 0L
                }
            }catch(e:CancellationException){throw e}catch(_:Exception){0L}
            VaultDatedItem(id,date.takeIf{it>0L}?:source.lastModified()/1000L)
        }.sortedByDescending{it.date}
    }
    suspend fun name(id:String):String=withContext(Dispatchers.IO){
        val source=file(id)
        DataInputStream(BufferedInputStream(FileInputStream(source))).use{input->
            if(input.readInt()==magic){
                val bytes=readBlock(input,key(),id,0)
                try{return@withContext metadata(bytes).name}finally{bytes.fill(0)}
            }
        }
        val sink=object:OutputStream(){override fun write(b:Int){};override fun write(b:ByteArray,off:Int,len:Int){}}
        decode(source,id,sink).name
    }
    suspend fun isVideo(id:String):Boolean=withContext(Dispatchers.IO){
        DataInputStream(BufferedInputStream(FileInputStream(file(id)))).use{input->
            if(input.readInt()!=magic)return@withContext false
            val bytes=readBlock(input,key(),id,0)
            try{metadata(bytes).mime.startsWith("video/")}finally{bytes.fill(0)}
        }
    }
    private data class Record(val fileOffset:Long,val plainOffset:Long,val length:Int,val index:Long)
    suspend fun openVideo(id:String):MediaDataSource=withContext(Dispatchers.IO){
        val input=RandomAccessFile(file(id),"r")
        val secret=key()
        try{
            require(input.readInt()==magic){"Invalid video format"}
            val header=readBlock(input,secret,id,0)
            val meta=try{metadata(header)}finally{header.fill(0)}
            require(meta.mime.startsWith("video/")){"Not a video"}
            val records=mutableListOf<Record>()
            var total=0L;var index=1L
            while(true){
                currentCoroutineContext().ensureActive()
                val offset=input.filePointer
                val encryptedSize=input.readInt()
                require(encryptedSize in 16..(blockSize+16)){"Invalid record size"}
                val len=encryptedSize-16
                if(len==0){
                    input.seek(offset)
                    val marker=readBlock(input,secret,id,index)
                    check(marker.isEmpty()&&input.filePointer==input.length()&&total>0){"Incomplete video"}
                    break
                }
                require(total+len<=maxBytes&&input.filePointer+12L+encryptedSize<=input.length()){"Invalid video size"}
                records.add(Record(offset,total,len,index++))
                total+=len;input.seek(input.filePointer+12L+encryptedSize)
            }
            val size=total
            object:MediaDataSource(){
                private var cachedIndex=-1
                private var cached=ByteArray(0)
                private var closed=false
                @Synchronized override fun getSize():Long=if(closed)-1L else size
                @Synchronized override fun readAt(position:Long,buffer:ByteArray,offset:Int,size:Int):Int{
                    if(closed)throw IOException("Private video closed")
                    if(position<0||position>=this.getSize())return -1
                    if(size==0)return 0
                    var pos=position;var written=0
                    try{
                        while(written<size&&pos<this.getSize()){
                            var lo=0;var hi=records.lastIndex
                            while(lo<hi){val mid=(lo+hi+1)/2;if(records[mid].plainOffset<=pos)lo=mid else hi=mid-1}
                            val record=records[lo]
                            if(cachedIndex!=lo){
                                cached.fill(0);cached=ByteArray(0);cachedIndex=-1
                                input.seek(record.fileOffset)
                                cached=readBlock(input,secret,id,record.index)
                                check(cached.size==record.length){"Modified video block"}
                                cachedIndex=lo
                            }
                            val start=(pos-record.plainOffset).toInt()
                            val n=minOf(size-written,cached.size-start)
                            if(n<=0)throw IOException("Invalid video position")
                            cached.copyInto(buffer,offset+written,start,start+n)
                            pos+=n;written+=n
                        }
                    }catch(e:Exception){throw IOException("Private video authentication or integrity check failed",e)}
                    return written
                }
                @Synchronized override fun close(){if(!closed){closed=true;cached.fill(0);cached=ByteArray(0);input.close()}}
            }
        }catch(e:Exception){input.close();throw e}
    }
    /** Decrypted previews are memory-only, serialized to limit peak allocations. */
    suspend fun imagePreview(id:String,maxSide:Int):Bitmap=previewMutex.withLock {
        withContext(Dispatchers.IO){
            val p=read(id)
            try{
                val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
                BitmapFactory.decodeByteArray(p.bytes,0,p.bytes.size,bounds)
                require(bounds.outWidth>0&&bounds.outHeight>0){"Unsupported image"}
                var sample=1
                while(maxOf(bounds.outWidth,bounds.outHeight)/sample>maxSide*2)sample*=2
                BitmapFactory.decodeByteArray(p.bytes,0,p.bytes.size,BitmapFactory.Options().apply{inSampleSize=sample})?:error("Unable to decode image")
            }finally{p.bytes.fill(0)}
        }
    }
    suspend fun thumbnail(id:String,video:Boolean):Bitmap? {
        if(!video)return imagePreview(id,192)
        return previewMutex.withLock {
            withContext(Dispatchers.IO){
                val source=openVideo(id)
                val retriever=MediaMetadataRetriever()
                try{
                    retriever.setDataSource(source)
                    retriever.getScaledFrameAtTime(0,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,256,256)
                }finally{try{retriever.release()}finally{source.close()}}
            }
        }
    }
    suspend fun export(id:String):android.net.Uri=withContext(Dispatchers.IO){
        val source=trashStore.activeFile(id)
        check(source.isFile){"Restore this item to Private Vault before exporting"}
        val meta=DataInputStream(BufferedInputStream(FileInputStream(source))).use{input->
            if(input.readInt()==magic){
                val bytes=readBlock(input,key(),id,0);try{metadata(bytes)}finally{bytes.fill(0)}
            }else null
        }?:decode(source,id,object:OutputStream(){override fun write(b:Int){};override fun write(b:ByteArray,off:Int,len:Int){}})
        val values=ContentValues().apply{
            put(MediaStore.Images.Media.DISPLAY_NAME,meta.name.substringAfterLast('/').substringAfterLast('\\'))
            put(MediaStore.Images.Media.MIME_TYPE,meta.mime);if(meta.date>0L)put("datetaken",meta.date*1000L);put(MediaStore.Images.Media.RELATIVE_PATH,if(meta.mime.startsWith("video/"))"Movies/Gallery" else "Pictures/Gallery");put(MediaStore.Images.Media.IS_PENDING,1)
        }
        val resolver=context.contentResolver
        val collection=if(meta.mime.startsWith("video/"))MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) else MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri=resolver.insert(collection,values)?:error("Unable to create image")
        try{
            val digest=MessageDigest.getInstance("SHA-256")
            resolver.openOutputStream(uri,"w")?.use{output->
                java.security.DigestOutputStream(output,digest).use{verified->decode(source,id,verified)}
            }?:error("Unable to write public media")
            val expected=digest.digest()
            val actual=MessageDigest.getInstance("SHA-256")
            resolver.openInputStream(uri)?.use{input->
                val buf=ByteArray(blockSize)
                try{while(true){currentCoroutineContext().ensureActive();val n=input.read(buf);if(n<0)break;if(n>0)actual.update(buf,0,n)}}finally{buf.fill(0)}
            }?:error("Unable to verify public media")
            check(MessageDigest.isEqual(expected,actual.digest())){"Public copy verification failed; private media retained"}
            currentCoroutineContext().ensureActive()
            check(resolver.update(uri,ContentValues().apply{put(MediaStore.Images.Media.IS_PENDING,0)},null,null)>0){"Could not publish exported media"}
        }catch(e:Exception){resolver.delete(uri,null,null);throw e}
        uri
    }
    /** Publish a verified public copy first, then remove the encrypted original. */
    suspend fun returnToGallery(id:String):Boolean {
        export(id)
        return withContext(Dispatchers.IO+NonCancellable){trashStore.activeFile(id).delete()}
    }

}

