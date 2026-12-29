package com.example.data.repository

import android.content.Context
import android.net.Uri
import com.example.data.local.PhotoRecordDao
import com.example.data.local.PhotoRecordEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File

class PhotoHistoryRepository(
    private val context: Context,
    private val photoRecordDao: PhotoRecordDao,
) {
    val allPhotos: Flow<List<PhotoRecordEntity>> = photoRecordDao.observeAll()

    suspend fun saveRecord(record: PhotoRecordEntity): Long {
        return photoRecordDao.insert(record)
    }

    suspend fun deletePhoto(record: PhotoRecordEntity) {
        withContext(Dispatchers.IO) {
            runCatching {
                val uri = Uri.parse(record.mediaUri)
                when (uri.scheme) {
                    "content" -> context.contentResolver.delete(uri, null, null)
                    "file" -> uri.path?.let { File(it).delete() }
                    else -> Unit
                }
            }
            photoRecordDao.deleteById(record.id)
        }
    }
}
