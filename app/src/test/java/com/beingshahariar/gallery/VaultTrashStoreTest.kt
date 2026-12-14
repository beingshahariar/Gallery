package com.beingshahariar.gallery

import org.junit.Test
import org.junit.Assert.*
import java.nio.file.Files
import java.util.UUID

class VaultTrashStoreTest {
    @Test fun reversibleCiphertextMoveAndPermanentDeleteOnlyFromTrash(){
        val root=Files.createTempDirectory("vault-test").toFile()
        try{
            val store=VaultTrashStore(root)
            val id=UUID.randomUUID().toString()
            val data=byteArrayOf(4,2,9,0,127)
            store.activeFile(id).writeBytes(data)
            assertThrows(IllegalStateException::class.java){store.deleteTrashed(id)}
            assertArrayEquals(data,store.activeFile(id).readBytes())
            store.moveToTrash(id)
            assertTrue(store.activeIds().isEmpty())
            assertEquals(listOf(id),store.trashIds())
            assertArrayEquals(data,store.readableFile(id).readBytes())
            val reopened=VaultTrashStore(root)
            reopened.restore(id)
            assertEquals(listOf(id),reopened.activeIds())
            assertTrue(reopened.trashIds().isEmpty())
            assertArrayEquals(data,reopened.activeFile(id).readBytes())
            reopened.moveToTrash(id)
            reopened.deleteTrashed(id)
            assertFalse(reopened.readableFile(id).exists())
        }finally{root.deleteRecursively()}
    }
    @Test fun collisionDoesNotOverwriteEitherFile(){
        val root=Files.createTempDirectory("vault-collision").toFile()
        try{
            val store=VaultTrashStore(root)
            val id=UUID.randomUUID().toString()
            store.activeFile(id).writeText("first")
            store.moveToTrash(id)
            store.activeFile(id).writeText("second")
            assertThrows(IllegalStateException::class.java){store.restore(id)}
            assertEquals("first",store.trashFile(id).readText())
            assertEquals("second",store.activeFile(id).readText())
        }finally{root.deleteRecursively()}
    }
}
