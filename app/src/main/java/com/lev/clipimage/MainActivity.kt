package com.lev.clipimage

import android.Manifest
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.lev.clipimage.databinding.ActivityMainBinding
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val writeExecutor = Executors.newSingleThreadExecutor()
    private val previewExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val refreshSeq = AtomicLong(0L)

    private lateinit var clipboardManager: ClipboardManager
    private var isEditingText = false
    private var imeWasVisible = false
    private var currentClipboardText: String = ""
    private var lastSelfWrittenUri: String? = null

    private val clipChangedListener = ClipboardManager.OnPrimaryClipChangedListener {
        mainHandler.post {
            if (!isFinishing && !isDestroyed && !isEditingText) {
                val currentUri = ClipboardImageHelper.getPrimaryClipUri(this)?.toString()
                if (currentUri != null && currentUri == lastSelfWrittenUri) {
                    // Already rendered directly from local file without FileProvider re-read
                    return@post
                }
                lastSelfWrittenUri = null
                refreshClipboardState()
            }
        }
    }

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

        clipboardManager = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        setupUnifiedClipboardBox()

        binding.btnInput.setOnClickListener {
            if (isEditingText) {
                finishTextEditMode(hideKeyboard = true, commitIfChanged = false)
            }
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

    override fun onResume() {
        super.onResume()
        clipboardManager.addPrimaryClipChangedListener(clipChangedListener)
        refreshClipboardState()
    }

    override fun onPause() {
        clipboardManager.removePrimaryClipChangedListener(clipChangedListener)
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            refreshClipboardState()
        }
    }

    private fun setupUnifiedClipboardBox() {
        binding.tvClipboardText.setOnClickListener {
            enterTextEditMode()
        }
        binding.btnRefresh.setOnClickListener {
            if (isEditingText) {
                finishTextEditMode(hideKeyboard = true, commitIfChanged = false)
            }
            lastSelfWrittenUri = null
            refreshClipboardState(showToastOnManual = true)
        }
        binding.btnToggleTextEdit.setOnClickListener {
            if (isEditingText) {
                finishTextEditMode(hideKeyboard = true, commitIfChanged = true)
            } else {
                enterTextEditMode()
            }
        }

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootScroll) { view, insets ->
            val imeVisible = insets.isVisible(WindowInsetsCompat.Type.ime())
            if (imeWasVisible && !imeVisible && isEditingText) {
                finishTextEditMode(hideKeyboard = false, commitIfChanged = true)
            }
            imeWasVisible = imeVisible
            ViewCompat.onApplyWindowInsets(view, insets)
        }
    }

    private fun enterTextEditMode() {
        if (isEditingText) return
        isEditingText = true

        binding.ivPreview.visibility = View.GONE
        binding.tvImageMeta.visibility = View.GONE
        binding.tvClipboardText.visibility = View.GONE
        binding.etClipboardText.visibility = View.VISIBLE
        binding.tvClipboardTitle.setText(R.string.clipboard_section_title)
        binding.btnToggleTextEdit.setText(R.string.btn_done_text)

        binding.etClipboardText.setText(currentClipboardText)
        binding.etClipboardText.setSelection(binding.etClipboardText.text?.length ?: 0)
        binding.etClipboardText.requestFocus()

        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        binding.etClipboardText.post {
            imm.showSoftInput(binding.etClipboardText, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun finishTextEditMode(hideKeyboard: Boolean, commitIfChanged: Boolean) {
        if (!isEditingText) return
        isEditingText = false

        val edited = binding.etClipboardText.text?.toString() ?: ""
        if (hideKeyboard) {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow(binding.etClipboardText.windowToken, 0)
        }
        binding.etClipboardText.clearFocus()
        binding.etClipboardText.visibility = View.GONE
        binding.btnToggleTextEdit.setText(R.string.btn_edit_text)

        if (commitIfChanged && edited != currentClipboardText) {
            currentClipboardText = edited
            lastSelfWrittenUri = null
            ClipboardImageHelper.writeClipboardText(this, edited)
            Toast.makeText(this, R.string.toast_text_copied, Toast.LENGTH_SHORT).show()
            showResult("已将文字写回剪贴板（${edited.length} 字）")
        }
        refreshClipboardState()
    }

    private fun refreshClipboardState(showToastOnManual: Boolean = false) {
        if (isEditingText || isFinishing || isDestroyed) return
        val currentUri = ClipboardImageHelper.getPrimaryClipUri(this)?.toString()
        if (!showToastOnManual && currentUri != null && currentUri == lastSelfWrittenUri) {
            return
        }

        val seq = refreshSeq.incrementAndGet()
        previewExecutor.execute {
            val snapshot = ClipboardImageHelper.inspectClipboardSnapshot(this)
            mainHandler.post {
                if (isFinishing || isDestroyed || isEditingText || seq != refreshSeq.get()) {
                    return@post
                }
                when (snapshot) {
                    is ClipboardImageHelper.ClipboardSnapshot.Image -> {
                        renderImagePreview(snapshot.preview)
                    }
                    is ClipboardImageHelper.ClipboardSnapshot.Text -> {
                        lastSelfWrittenUri = null
                        currentClipboardText = snapshot.text
                        binding.ivPreview.setImageDrawable(null)
                        binding.ivPreview.visibility = View.GONE
                        binding.tvImageMeta.visibility = View.GONE
                        binding.tvClipboardText.visibility = View.VISIBLE
                        binding.tvClipboardTitle.text = "当前剪贴板 · 文字"
                        binding.tvClipboardText.text = snapshot.text
                        binding.tvClipboardText.alpha = 1.0f
                    }
                    ClipboardImageHelper.ClipboardSnapshot.Empty -> {
                        lastSelfWrittenUri = null
                        currentClipboardText = ""
                        binding.ivPreview.setImageDrawable(null)
                        binding.ivPreview.visibility = View.GONE
                        binding.tvImageMeta.visibility = View.GONE
                        binding.tvClipboardText.visibility = View.VISIBLE
                        binding.tvClipboardTitle.text = getString(R.string.clipboard_section_title)
                        binding.tvClipboardText.setText(R.string.clipboard_empty)
                        binding.tvClipboardText.alpha = 0.6f
                    }
                }
                if (showToastOnManual) {
                    Toast.makeText(this, "已刷新剪贴板", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun renderImagePreview(preview: ClipboardImageHelper.ClipboardPreview) {
        currentClipboardText = ""
        binding.tvClipboardTitle.text = "当前剪贴板 · 图片"
        binding.ivPreview.setImageBitmap(preview.bitmap)
        binding.ivPreview.visibility = View.VISIBLE
        binding.tvImageMeta.text = String.format(
            Locale.US,
            "%d×%d · %s · %s",
            preview.width,
            preview.height,
            preview.mimeType.removePrefix("image/").uppercase(Locale.US),
            formatSize(preview.sizeBytes)
        )
        binding.tvImageMeta.visibility = View.VISIBLE
        binding.tvClipboardText.visibility = View.GONE
    }

    private fun handleInputImage(uri: android.net.Uri) {
        setBusy(true)
        writeExecutor.execute {
            val result = ClipboardImageHelper.copyImageUriToClipboard(this, uri)
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                setBusy(false)
                when (result) {
                    is ClipboardImageHelper.CopyResult.Success -> {
                        lastSelfWrittenUri = result.contentUri.toString()
                        Toast.makeText(this, R.string.toast_copied, Toast.LENGTH_SHORT).show()
                        showResult(
                            "已写入剪贴板（${result.width}×${result.height}，${formatSize(result.sizeBytes)} · 本机耗时 ${result.elapsedMs} ms）"
                        )
                        // Decode preview directly from local file without FileProvider IPC re-read
                        val seq = refreshSeq.incrementAndGet()
                        previewExecutor.execute {
                            val preview = ClipboardImageHelper.decodePreviewFromFile(
                                result.file,
                                result.width,
                                result.height,
                                result.mimeType,
                                result.sizeBytes
                            )
                            mainHandler.post {
                                if (isFinishing || isDestroyed || isEditingText || seq != refreshSeq.get()) {
                                    return@post
                                }
                                if (preview != null) {
                                    renderImagePreview(preview)
                                }
                            }
                        }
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
        writeExecutor.execute {
            val result = ClipboardImageHelper.saveClipboardImageToGallery(this)
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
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

    private fun setBusy(busy: Boolean) {
        binding.btnInput.isEnabled = !busy
        binding.btnSave.isEnabled = !busy
    }

    private fun showResult(message: String) {
        binding.tvActionResult.text = message
        binding.tvActionResult.visibility = View.VISIBLE
    }

    private fun formatSize(bytes: Long): String {
        return when {
            bytes < 1024L -> "${bytes} B"
            bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
            else -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        writeExecutor.shutdown()
        previewExecutor.shutdown()
    }
}
