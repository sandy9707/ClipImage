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

    private var preparedImage: ClipboardImageHelper.PreparedImage? = null
    private var prepareFinished = false
    private var hasWindowFocusFlag = false
    private var committed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val incomingUri = extractSharedImageUri(intent)
        if (incomingUri == null) {
            Toast.makeText(this, R.string.toast_copy_failed, Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        // Stream-copy immediately while the incoming share URI permission is active
        ioExecutor.execute {
            val prepared = ClipboardImageHelper.prepareImageFile(this, incomingUri)
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                preparedImage = prepared
                prepareFinished = true
                tryCommitWhenFocused()
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            hasWindowFocusFlag = true
            tryCommitWhenFocused()
        }
    }

    private fun tryCommitWhenFocused() {
        if (committed || !prepareFinished || !hasWindowFocusFlag || isFinishing || isDestroyed) {
            return
        }
        committed = true

        val prepared = preparedImage
        if (prepared == null) {
            Toast.makeText(this, R.string.toast_copy_failed, Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        // Write clipboard on main thread while window has focus so Android 10+ & IME sync accept it
        ClipboardImageHelper.commitPreparedImageToClipboard(this, prepared)
        Toast.makeText(this, R.string.toast_copied, Toast.LENGTH_SHORT).show()

        // Hold window focus briefly so cross-device clipboard/IME observers can read the URI before exit
        mainHandler.postDelayed({
            if (!isFinishing && !isDestroyed) {
                finish()
            }
        }, 450L)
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
        mainHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
        ioExecutor.shutdown()
    }
}
