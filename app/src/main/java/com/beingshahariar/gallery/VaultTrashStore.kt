package com.beingshahariar.gallery

import java.io.File
import java.util.UUID

/** Moves ciphertext only, within app-private storage. Never publishes or decrypts media. */
internal class VaultTrashStore(private val root:File){
    private val trash=File(root,"trash")
    private fun path(dir:File,id:String):File {
        require(runCatching{UUID.fromString(id).toString()==id}.getOrDefault(false))
        return File(dir,id+".enc")
    }
    private fun ids(dir:File):List<String> = dir.listFiles()?.filter{it.isFile&&it.extension=="enc"&&runCatching{UUID.fromString(it.nameWithoutExtension).toString()==it.nameWithoutExtension}.getOrDefault(false)}?.sortedByDescending{it.lastModified()}?.map{it.nameWithoutExtension}.orEmpty()
    fun activeIds()=ids(root)
    fun trashIds()=ids(trash)
    fun activeFile(id:String)=path(root,id)
    fun trashFile(id:String)=path(trash,id)
    fun readableFile(id:String):File=activeFile(id).let{if(it.exists())it else trashFile(id)}
    @Synchronized fun moveToTrash(id:String){
        check(trash.isDirectory||trash.mkdirs()){"Unable to open private Trash"}
        move(activeFile(id),trashFile(id))
    }
    @Synchronized fun restore(id:String){move(trashFile(id),activeFile(id))}
    private fun move(from:File,to:File){
        check(from.isFile&&!to.exists()){"Private media is missing or destination already exists"}
        check(from.renameTo(to)){"Could not move private media; original retained"}
    }
    @Synchronized fun deleteTrashed(id:String){
        check(trashFile(id).delete()){"Unable to delete private Trash item"}
    }
}
