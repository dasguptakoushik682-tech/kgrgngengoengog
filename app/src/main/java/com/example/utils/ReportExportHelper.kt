package com.example.utils

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import com.example.data.model.ExamResult
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ReportExportHelper {

    fun generateResultsPdf(
        context: Context,
        reportTitle: String,
        subtitle: String,
        results: List<ExamResult>
    ): Result<Uri> = generateResultsPdfWithFile(context, reportTitle, subtitle, results).map { it.first }

    fun generateResultsPdfWithFile(
        context: Context,
        reportTitle: String,
        subtitle: String,
        results: List<ExamResult>
    ): Result<Pair<Uri, File>> {
        return try {
            val reportsDir = File(context.cacheDir, "reports").apply { mkdirs() }
            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val pdfFile = File(reportsDir, "Vidyasagar_Report_$timestamp.pdf")

            val document = PdfDocument()
            try {
                val pageWidth = 595
                val pageHeight = 842
                var pageNumber = 1
                var pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create()
                var page = document.startPage(pageInfo)
                var canvas = page.canvas

                val headerPaint = Paint().apply {
                    color = Color.rgb(6, 18, 36)
                    style = Paint.Style.FILL
                }
                val titlePaint = Paint().apply {
                    color = Color.rgb(56, 189, 248)
                    textSize = 18f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                }
                val subPaint = Paint().apply {
                    color = Color.rgb(226, 232, 240)
                    textSize = 11f
                }
                val colPaint = Paint().apply {
                    color = Color.rgb(15, 23, 42)
                    textSize = 11f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                }
                val rowPaint = Paint().apply {
                    color = Color.rgb(30, 41, 59)
                    textSize = 10f
                }
                val linePaint = Paint().apply {
                    color = Color.rgb(203, 213, 225)
                    strokeWidth = 1f
                }

                fun drawHeader(c: android.graphics.Canvas) {
                    c.drawRect(0f, 0f, pageWidth.toFloat(), 92f, headerPaint)
                    c.drawText("VIDYASAGAR INSTITUTE", 32f, 34f, titlePaint)
                    c.drawText(reportTitle, 32f, 56f, subPaint)
                    c.drawText(subtitle, 32f, 74f, subPaint)
                }

                drawHeader(canvas)
                var y = 120f
                canvas.drawText("Rank", 32f, y, colPaint)
                canvas.drawText("Student", 72f, y, colPaint)
                canvas.drawText("Semester", 220f, y, colPaint)
                canvas.drawText("Subject", 300f, y, colPaint)
                canvas.drawText("Marks", 415f, y, colPaint)
                canvas.drawText("%", 480f, y, colPaint)
                canvas.drawText("Status", 525f, y, colPaint)
                y += 8f
                canvas.drawLine(32f, y, 563f, y, linePaint)
                y += 18f

                results.forEach { res ->
                    if (y > pageHeight - 60) {
                        document.finishPage(page)
                        pageNumber += 1
                        pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create()
                        page = document.startPage(pageInfo)
                        canvas = page.canvas
                        drawHeader(canvas)
                        y = 120f
                    }
                    val rankStr = if (res.rank > 0) "#${res.rank}" else "-"
                    canvas.drawText(rankStr, 32f, y, rowPaint)
                    canvas.drawText(res.studentName.take(22), 72f, y, rowPaint)
                    canvas.drawText(res.semester.take(12), 220f, y, rowPaint)
                    canvas.drawText(res.subject.take(18), 300f, y, rowPaint)
                    canvas.drawText("${res.finalMarks}/${res.totalMarks}", 415f, y, rowPaint)
                    canvas.drawText(String.format(Locale.US, "%.1f%%", res.percentage), 480f, y, rowPaint)
                    canvas.drawText(res.status.uppercase(Locale.US), 525f, y, rowPaint)
                    y += 18f
                }

                document.finishPage(page)
                FileOutputStream(pdfFile).use { out -> document.writeTo(out) }
            } finally {
                runCatching { document.close() }
            }

            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                pdfFile
            )
            Result.success(uri to pdfFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun generateResultsCsvForExcel(
        context: Context,
        reportTitle: String,
        results: List<ExamResult>
    ): Result<Uri> = generateResultsCsvWithFile(context, reportTitle, results).map { it.first }

    fun generateResultsCsvWithFile(
        context: Context,
        reportTitle: String,
        results: List<ExamResult>
    ): Result<Pair<Uri, File>> {
        return try {
            val reportsDir = File(context.cacheDir, "reports").apply { mkdirs() }
            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val csvFile = File(reportsDir, "Vidyasagar_Excel_$timestamp.csv")

            val sb = StringBuilder()
            // UTF-8 BOM so Microsoft Excel reads Bengali & English cleanly
            sb.append('\uFEFF')
            sb.append("VIDYASAGAR INSTITUTE - ${escapeCsv(reportTitle)}\n")
            sb.append("Rank,Student Name,Semester,Subject,Exam,Correct,Incorrect,Original Marks,Final Marks,Total Marks,Percentage,Status\n")
            results.forEach { res ->
                sb.append(
                    listOf(
                        if (res.rank > 0) res.rank.toString() else "-",
                        escapeCsv(res.studentName),
                        escapeCsv(res.semester),
                        escapeCsv(res.subject),
                        escapeCsv(res.examTitle),
                        res.correctCount.toString(),
                        res.incorrectCount.toString(),
                        res.originalMarks.toString(),
                        res.finalMarks.toString(),
                        res.totalMarks.toString(),
                        String.format(Locale.US, "%.2f", res.percentage),
                        res.status.uppercase(Locale.US)
                    ).joinToString(",")
                ).append("\n")
            }

            csvFile.writeText(sb.toString(), Charsets.UTF_8)
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                csvFile
            )
            Result.success(uri to csvFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun escapeCsv(raw: String): String {
        val escaped = raw.replace("\"", "\"\"")
        return "\"$escaped\""
    }

    fun buildMeritShareSummary(title: String, results: List<ExamResult>): String {
        val sb = StringBuilder()
        sb.append("*VIDYASAGAR INSTITUTE*\n")
        sb.append("*$title*\n\n")
        if (results.isEmpty()) {
            sb.append("No evaluated results available yet.")
        } else {
            results.take(25).forEach { res ->
                val rankLabel = if (res.rank > 0) "Rank ${res.rank}" else "Pending"
                sb.append("$rankLabel | ${res.studentName} (${res.semester}) — ${res.finalMarks}/${res.totalMarks} (${String.format(Locale.US, "%.1f", res.percentage)}%) [${res.status.uppercase(Locale.US)}]\n")
            }
        }
        return sb.toString()
    }

    fun shareToWhatsApp(
        context: Context,
        fileUri: Uri?,
        mimeType: String,
        message: String
    ) {
        val baseIntent = Intent(Intent.ACTION_SEND).apply {
            type = if (fileUri != null) mimeType else "text/plain"
            putExtra(Intent.EXTRA_TEXT, message)
            if (fileUri != null) {
                putExtra(Intent.EXTRA_STREAM, fileUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }

        val whatsappIntent = Intent(baseIntent).apply {
            setPackage("com.whatsapp")
        }
        try {
            context.startActivity(whatsappIntent)
        } catch (_: ActivityNotFoundException) {
            try {
                context.startActivity(Intent.createChooser(baseIntent, "Share Report / Merit List"))
            } catch (_: Exception) {
                Toast.makeText(context, "No sharing app found on this device.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun shareFile(context: Context, uri: Uri, mimeType: String, chooserTitle: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            context.startActivity(Intent.createChooser(intent, chooserTitle))
        } catch (_: Exception) {
            Toast.makeText(context, "Unable to open share sheet.", Toast.LENGTH_SHORT).show()
        }
    }
}
