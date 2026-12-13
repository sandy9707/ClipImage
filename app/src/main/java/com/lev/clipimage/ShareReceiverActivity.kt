package com.lev.clipimage

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.IntentCompat
import java.util.concurrent.Executors

class ShareReceiverActivity : AppCompatActivity() {

    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val incomingUri = extractSharedImageUri(intent)
        if (incomingUri == null) {
            Toast.makeText(this, R.string.toast_copy_failed, Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        ioExecutor.execute {
            val result = ClipboardImageHelper.copyImageUriToClipboard(this, incomingUri)
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                val toastRes = if (result is ClipboardImageHelper.CopyResult.Success) {
                    R.string.toast_copied
                } else {
                    R.string.toast_copy_failed
                }
                Toast.makeText(this, toastRes, Toast.LENGTH_SHORT).show()
                finish()
            }
        }
    }

    private fun extractSharedImageUri(intent: Intent?): Uri? {
        if (intent == null || intent.action != Intent.ACTION_SEND) return null
        val streamUri = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
        if (streamUri != null) return streamUri
        val clipData = intent.clipData
        if (clipData != null && clipData.itemCount > 0) {
            return clipData.getItemAt(0).uri
        }
        return null
    }

    override fun onDestroy() {
        super.onDestroy()
        ioExecutor.shutdown()
    }
}
