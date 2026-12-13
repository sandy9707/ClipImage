package com.lev.clipimage

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.lev.clipimage.databinding.ActivityMainBinding
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private val pickMediaLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            handleInputImage(uri)
        }
    }

    private val legacyStoragePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            performSaveClipboardImage()
        } else {
            showResult("未授予存储权限，无法保存到相册")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnInput.setOnClickListener {
            pickMediaLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        }

        binding.btnSave.setOnClickListener {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED
            ) {
                legacyStoragePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            } else {
                performSaveClipboardImage()
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            refreshClipboardPreview()
        }
    }

    private fun handleInputImage(uri: android.net.Uri) {
        setBusy(true)
        ioExecutor.execute {
            val result = ClipboardImageHelper.copyImageUriToClipboard(this, uri)
            mainHandler.post {
                setBusy(false)
                when (result) {
                    is ClipboardImageHelper.CopyResult.Success -> {
                        Toast.makeText(this, R.string.toast_copied, Toast.LENGTH_SHORT).show()
                        showResult("已写入剪贴板（${result.width}×${result.height}，${formatSize(result.sizeBytes)}）")
                        refreshClipboardPreview()
                    }
                    is ClipboardImageHelper.CopyResult.Failure -> {
                        Toast.makeText(this, R.string.toast_copy_failed, Toast.LENGTH_SHORT).show()
                        showResult("写入失败：${result.reason}")
                    }
                }
            }
        }
    }

    private fun performSaveClipboardImage() {
        setBusy(true)
        ioExecutor.execute {
            val result = ClipboardImageHelper.saveClipboardImageToGallery(this)
            mainHandler.post {
                setBusy(false)
                when (result) {
                    is ClipboardImageHelper.SaveResult.Success -> {
                        Toast.makeText(this, R.string.toast_saved, Toast.LENGTH_SHORT).show()
                        showResult("已保存：${result.relativePath}/${result.displayName}")
                    }
                    ClipboardImageHelper.SaveResult.NoImage -> {
                        Toast.makeText(this, R.string.toast_no_clipboard_image, Toast.LENGTH_SHORT).show()
                        showResult(getString(R.string.toast_no_clipboard_image))
                    }
                    is ClipboardImageHelper.SaveResult.Failure -> {
                        Toast.makeText(this, R.string.toast_save_failed, Toast.LENGTH_SHORT).show()
                        showResult("保存失败：${result.reason}")
                    }
                }
            }
        }
    }

    private fun refreshClipboardPreview() {
        ioExecutor.execute {
            val preview = ClipboardImageHelper.inspectClipboardImage(this)
            mainHandler.post {
                if (preview != null) {
                    binding.ivPreview.setImageBitmap(preview.bitmap)
                    binding.ivPreview.visibility = View.VISIBLE
                    binding.tvPreviewStatus.text = String.format(
                        Locale.US,
                        "剪贴板图片：%d×%d · %s · %s",
                        preview.width,
                        preview.height,
                        preview.mimeType.removePrefix("image/").uppercase(Locale.US),
                        formatSize(preview.sizeBytes)
                    )
                } else {
                    binding.ivPreview.setImageDrawable(null)
                    binding.ivPreview.visibility = View.GONE
                    binding.tvPreviewStatus.text = getString(R.string.preview_empty)
                }
            }
        }
    }

    private fun setBusy(busy: Boolean) {
        binding.btnInput.isEnabled = !busy
        binding.btnSave.isEnabled = !busy
    }

    private fun showResult(message: String) {
        binding.tvActionResult.text = message
        binding.tvActionResult.visibility = View.VISIBLE
    }

    private fun formatSize(bytes: Int): String {
        return when {
            bytes < 1024 -> "${bytes} B"
            bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
            else -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        ioExecutor.shutdown()
    }
}
