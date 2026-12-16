package com.example.system

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import com.example.data.local.ChatMessageEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object ChatDocumentExporter {

    fun copyToClipboard(context: Context, label: String, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    fun sharePlainText(context: Context, title: String, text: String) {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, text)
        }
        val chooser = Intent.createChooser(sendIntent, title).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    fun buildFormattedTranscript(
        channelTitle: String,
        gitRepo: String,
        messages: List<ChatMessageEntity>
    ): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        return buildString {
            appendLine("SWI CORE — GOVERNED AI TRANSCRIPT")
            appendLine("Channel: $channelTitle | Git Discipline: $gitRepo")
            appendLine("Generated: ${fmt.format(Date())}")
            appendLine("==================================================")
            appendLine()
            messages.forEach { m ->
                val who = if (m.role == "user") "OPERATOR" else "${m.personaId.uppercase()} (${m.modelLabel})"
                appendLine("[$who] • ${fmt.format(Date(m.createdAt))} • [${m.governanceStatus}]")
                appendLine(m.content)
                appendLine()
            }
        }
    }

    suspend fun generate1200DpiJpgBytes(
        channelTitle: String,
        gitRepo: String,
        messages: List<ChatMessageEntity>
    ): ByteArray = withContext(Dispatchers.Default) {
        val widthPx = 2400
        val pad = 96
        val contentWidth = widthPx - (pad * 2)
        val fmt = SimpleDateFormat("MMM d HH:mm", Locale.US)

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 58f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0369A1")
            textSize = 30f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        }
        val rolePaintUser = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0284C7")
            textSize = 32f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        val rolePaintAi = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#B45309")
            textSize = 32f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E293B")
            textSize = 34f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }

        val slice = messages.takeLast(18)
        val layouts = slice.map { msg ->
            val role = if (msg.role == "user") "OPERATOR" else "${msg.personaId.uppercase()} • ${msg.modelLabel}"
            val header = "$role  (${fmt.format(Date(msg.createdAt))})  [${msg.governanceStatus}]"
            val bodyLayout = StaticLayout.Builder.obtain(msg.content, 0, msg.content.length, bodyPaint, contentWidth - 48)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(8f, 1f)
                .build()
            Triple(msg.role == "user", header, bodyLayout)
        }

        val totalHeight = (320 + layouts.sumOf { it.third.height + 110 }).coerceIn(1200, 11500)
        val bitmap = Bitmap.createBitmap(widthPx, totalHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.parseColor("#F8FAFC"))

        val headerBgPaint = Paint().apply { color = Color.parseColor("#E0F2FE") }
        canvas.drawRect(0f, 0f, widthPx.toFloat(), 230f, headerBgPaint)

        canvas.drawText("SWI CORE — GOVERNED EXPORT (1200 DPI)", pad.toFloat(), 105f, titlePaint)
        canvas.drawText("Channel: $channelTitle • Repo: $gitRepo", pad.toFloat(), 165f, subPaint)

        var y = 290f
        val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            color = Color.parseColor("#CBD5E1")
        }

        for ((isUser, header, layout) in layouts) {
            val cardHeight = 84f + layout.height
            if (y + cardHeight > totalHeight - 40f) break
            canvas.drawRoundRect(
                pad.toFloat(),
                y,
                (widthPx - pad).toFloat(),
                y + cardHeight,
                24f,
                24f,
                boxPaint
            )
            canvas.drawRoundRect(
                pad.toFloat(),
                y,
                (widthPx - pad).toFloat(),
                y + cardHeight,
                24f,
                24f,
                borderPaint
            )
            canvas.drawText(header, (pad + 24).toFloat(), y + 48f, if (isUser) rolePaintUser else rolePaintAi)
            canvas.save()
            canvas.translate((pad + 24).toFloat(), y + 66f)
            layout.draw(canvas)
            canvas.restore()
            y += cardHeight + 32f
        }

        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 96, out)
        bitmap.recycle()
        patchJpegJfifDpi(out.toByteArray(), dpi = 1200)
    }

    /**
     * Patches the JPEG APP0 JFIF header so Xdensity and Ydensity explicitly declare 1200 DPI.
     */
    private fun patchJpegJfifDpi(jpeg: ByteArray, dpi: Int): ByteArray {
        if (jpeg.size < 20) return jpeg
        val copy = jpeg.copyOf()
        // Standard JPEG JFIF APP0 starts at offset 2: FF E0 [lenH lenL] 'J' 'F' 'I' 'F' 00 [verH verL] [units] [xH xL] [yH yL]
        if (copy[0] == 0xFF.toByte() && copy[1] == 0xD8.toByte() &&
            copy[2] == 0xFF.toByte() && copy[3] == 0xE0.toByte() &&
            copy[6] == 'J'.code.toByte() && copy[7] == 'F'.code.toByte() &&
            copy[8] == 'I'.code.toByte() && copy[9] == 'F'.code.toByte()
        ) {
            copy[13] = 1 // 1 = dots per inch
            copy[14] = ((dpi shr 8) and 0xFF).toByte()
            copy[15] = (dpi and 0xFF).toByte()
            copy[16] = ((dpi shr 8) and 0xFF).toByte()
            copy[17] = (dpi and 0xFF).toByte()
        }
        return copy
    }

    suspend fun generatePdfBytes(
        channelTitle: String,
        gitRepo: String,
        messages: List<ChatMessageEntity>
    ): ByteArray = withContext(Dispatchers.Default) {
        val pdf = PdfDocument()
        val pageWidth = 595
        val pageHeight = 842
        val margin = 40
        val usableWidth = pageWidth - (margin * 2)

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 15f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val metaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.DKGRAY
            textSize = 9.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 10.5f
        }

        var pageNum = 1
        var page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
        var canvas = page.canvas
        var y = 46f

        canvas.drawText("SWI Core — Governed Transcript ($channelTitle)", margin.toFloat(), y, titlePaint)
        y += 16f
        canvas.drawText("Git Discipline: $gitRepo • Exported: ${Date()}", margin.toFloat(), y, metaPaint)
        y += 22f

        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        messages.forEach { msg ->
            val who = if (msg.role == "user") "OPERATOR" else "${msg.personaId.uppercase()} (${msg.modelLabel})"
            val header = "[$who] ${fmt.format(Date(msg.createdAt))} [${msg.governanceStatus}]"
            val layout = StaticLayout.Builder.obtain(msg.content, 0, msg.content.length, bodyPaint, usableWidth)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .build()

            if (y + 24f + layout.height > pageHeight - margin) {
                pdf.finishPage(page)
                pageNum++
                page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                canvas = page.canvas
                y = 46f
            }
            canvas.drawText(header, margin.toFloat(), y, metaPaint)
            y += 14f
            canvas.save()
            canvas.translate(margin.toFloat(), y)
            layout.draw(canvas)
            canvas.restore()
            y += layout.height + 16f
        }

        pdf.finishPage(page)
        val out = ByteArrayOutputStream()
        pdf.writeTo(out)
        pdf.close()
        out.toByteArray()
    }

    suspend fun generateWordDocxBytes(
        channelTitle: String,
        gitRepo: String,
        messages: List<ChatMessageEntity>
    ): ByteArray = withContext(Dispatchers.Default) {
        val contentTypes = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
</Types>"""

        val rels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
</Relationships>"""

        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val paragraphs = buildString {
            append(docxParagraph("SWI CORE — GOVERNED AI TRANSCRIPT", bold = true))
            append(docxParagraph("Channel: $channelTitle | Git Discipline: $gitRepo", bold = false))
            append(docxParagraph("Exported: ${fmt.format(Date())}", bold = false))
            append(docxParagraph("--------------------------------------------------", bold = false))
            messages.forEach { m ->
                val who = if (m.role == "user") "OPERATOR" else "${m.personaId.uppercase()} (${m.modelLabel})"
                append(docxParagraph("[$who] • ${fmt.format(Date(m.createdAt))} • [${m.governanceStatus}]", bold = true))
                m.content.lines().forEach { line ->
                    append(docxParagraph(line, bold = false))
                }
                append(docxParagraph("", bold = false))
            }
        }

        val documentXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
  <w:body>
    $paragraphs
    <w:sectPr/>
  </w:body>
</w:document>"""

        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            listOf(
                "[Content_Types].xml" to contentTypes,
                "_rels/.rels" to rels,
                "word/document.xml" to documentXml
            ).forEach { (name, xml) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(xml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        out.toByteArray()
    }

    private fun docxParagraph(text: String, bold: Boolean): String {
        val esc = text
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
        val rPr = if (bold) "<w:rPr><w:b/></w:rPr>" else ""
        return "<w:p><w:r>$rPr<w:t xml:space=\"preserve\">$esc</w:t></w:r></w:p>\n"
    }

    suspend fun writeBytesToUri(context: Context, uri: Uri, bytes: ByteArray): Result<Long> =
        withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(bytes)
                } ?: error("Unable to open destination file.")
                bytes.size.toLong()
            }
        }

    suspend fun shareBytesAsFile(
        context: Context,
        fileName: String,
        mimeType: String,
        bytes: ByteArray
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val file = File(exportDir, fileName)
            file.writeBytes(bytes)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(shareIntent, "Share $fileName").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        }
    }
}
