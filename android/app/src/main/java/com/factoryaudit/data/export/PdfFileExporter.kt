package com.factoryaudit.data.export

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.factoryaudit.data.local.entity.AuditAction
import com.factoryaudit.data.local.entity.AuditLogEntity
import com.factoryaudit.data.local.entity.ClientEntity
import com.factoryaudit.data.local.entity.ClientQualityLotEntity
import com.factoryaudit.data.local.entity.LedgerEntryEntity
import com.factoryaudit.data.local.entity.LedgerEntryType
import com.factoryaudit.domain.model.ClientStatus
import com.factoryaudit.domain.model.derivedStatus
import com.factoryaudit.domain.model.pendingLots
import com.factoryaudit.domain.model.progressFraction
import com.factoryaudit.ui.common.Formatters
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

interface PdfFileExporter {
    suspend fun writeClientConfirmationPdfToCache(
        fileName: String,
        client: ClientEntity,
        qualityLots: List<ClientQualityLotEntity>,
        ledgerEntries: List<LedgerEntryEntity> = emptyList(),
        logs: List<AuditLogEntity>,
        generatedAtMillis: Long,
    ): Uri
}

/**
 * Generates an A4 multi-page Party Ledger & Client Lot Confirmation PDF report using Android's
 * native [PdfDocument] API and returns a [FileProvider] content URI ready for sharing or saving.
 */
@Singleton
class AndroidPdfFileExporter @Inject constructor(
    @ApplicationContext private val context: Context,
) : PdfFileExporter {

    override suspend fun writeClientConfirmationPdfToCache(
        fileName: String,
        client: ClientEntity,
        qualityLots: List<ClientQualityLotEntity>,
        ledgerEntries: List<LedgerEntryEntity>,
        logs: List<AuditLogEntity>,
        generatedAtMillis: Long,
    ): Uri = withContext(Dispatchers.IO) {
        val exportDir = File(context.cacheDir, EXPORTS_DIR).apply {
            if (!exists()) mkdirs()
        }
        val safeName = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val file = File(exportDir, safeName)

        val document = PdfDocument()
        try {
            renderConfirmationReport(
                document = document,
                client = client,
                qualityLots = qualityLots,
                ledgerEntries = ledgerEntries,
                logs = logs,
                generatedAtMillis = generatedAtMillis,
            )
            FileOutputStream(file).use { out ->
                document.writeTo(out)
            }
        } finally {
            document.close()
        }

        // Also save a copy into device Downloads/FactoryAudit on Android 10+ (zero permissions required)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                saveCopyToDownloads(file = file, displayName = safeName)
            }
        }

        FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
    }

    private fun saveCopyToDownloads(file: File, displayName: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, displayName)
            put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/FactoryAudit")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val itemUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return
        try {
            resolver.openOutputStream(itemUri)?.use { out ->
                file.inputStream().use { input ->
                    input.copyTo(out)
                }
            }
            val completedValues = ContentValues().apply {
                put(MediaStore.Downloads.IS_PENDING, 0)
            }
            resolver.update(itemUri, completedValues, null, null)
        } catch (t: Throwable) {
            resolver.delete(itemUri, null, null)
            throw t
        }
    }

    private fun renderConfirmationReport(
        document: PdfDocument,
        client: ClientEntity,
        qualityLots: List<ClientQualityLotEntity>,
        ledgerEntries: List<LedgerEntryEntity>,
        logs: List<AuditLogEntity>,
        generatedAtMillis: Long,
    ) {
        val navy = Color.rgb(26, 43, 76)
        val slateText = Color.rgb(30, 41, 59)
        val mutedText = Color.rgb(100, 116, 139)
        val borderLight = Color.rgb(203, 213, 225)
        val surfaceTint = Color.rgb(248, 250, 252)
        val trackGray = Color.rgb(226, 232, 240)
        val green = Color.rgb(22, 163, 74)
        val amber = Color.rgb(217, 119, 6)
        val neutralGray = Color.rgb(100, 116, 139)

        val status = client.derivedStatus
        val statusColor = when (status) {
            ClientStatus.COMPLETED -> green
            ClientStatus.IN_PROGRESS -> amber
            ClientStatus.NOT_STARTED -> neutralGray
        }
        val statusLabel = when (status) {
            ClientStatus.COMPLETED -> "COMPLETED"
            ClientStatus.IN_PROGRESS -> "IN PROGRESS"
            ClientStatus.NOT_STARTED -> "NOT STARTED"
        }

        val refDate = REF_DATE_FORMATTER.format(
            Instant.ofEpochMilli(generatedAtMillis).atZone(ZoneId.systemDefault()),
        )
        val shortId = client.id.replace("-", "").take(6).uppercase(Locale.US)
        val docRef = "FA-CONF-$refDate-$shortId"
        val generatedFormatted = Formatters.formatDateTime(generatedAtMillis)

        // Reusable paints
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1f
        }
        val headerTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 18f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val headerSubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(203, 213, 225)
            textSize = 9.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val headerRightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 9f
            textAlign = Paint.Align.RIGHT
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val sectionTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = navy
            textSize = 11.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = mutedText
            textSize = 8.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = slateText
            textSize = 11f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = slateText
            textSize = 9.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val tableHeaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 8.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val tableCellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = slateText
            textSize = 8.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val kpiValuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 20f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = mutedText
            textSize = 8f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }

        var pageNumber = 1
        var currentPage = document.startPage(
            PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create(),
        )
        var canvas = currentPage.canvas
        var y = 0f

        fun drawFooter(c: Canvas, pageNum: Int) {
            strokePaint.color = borderLight
            c.drawLine(MARGIN_X, PAGE_HEIGHT - 38f, PAGE_WIDTH - MARGIN_X, PAGE_HEIGHT - 38f, strokePaint)
            footerPaint.textAlign = Paint.Align.LEFT
            c.drawText(
                "Factory Audit · Client Lot Confirmation ($docRef)",
                MARGIN_X,
                PAGE_HEIGHT - 22f,
                footerPaint,
            )
            footerPaint.textAlign = Paint.Align.RIGHT
            c.drawText("Page $pageNum", PAGE_WIDTH - MARGIN_X, PAGE_HEIGHT - 22f, footerPaint)
            footerPaint.textAlign = Paint.Align.LEFT
        }

        fun drawContinuationHeader(c: Canvas) {
            fillPaint.color = navy
            c.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), 44f, fillPaint)
            headerTitlePaint.textSize = 12f
            c.drawText("FACTORY AUDIT — CLIENT LOT CONFIRMATION", MARGIN_X, 27f, headerTitlePaint)
            headerTitlePaint.textSize = 18f
            c.drawText(docRef, PAGE_WIDTH - MARGIN_X, 27f, headerRightPaint)
            y = 64f
        }

        fun startNextPage() {
            drawFooter(canvas, pageNumber)
            document.finishPage(currentPage)
            pageNumber += 1
            currentPage = document.startPage(
                PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create(),
            )
            canvas = currentPage.canvas
            drawContinuationHeader(canvas)
        }

        fun ensureSpace(neededHeight: Float) {
            if (y + neededHeight > PAGE_HEIGHT - BOTTOM_LIMIT) {
                startNextPage()
            }
        }

        // --- 1. Top Header Banner ---
        fillPaint.color = navy
        canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), 84f, fillPaint)
        canvas.drawText("FACTORY AUDIT", MARGIN_X, 38f, headerTitlePaint)
        canvas.drawText("CLIENT LOT CONFIRMATION REPORT", MARGIN_X, 56f, headerSubPaint)
        canvas.drawText("Ref: $docRef", PAGE_WIDTH - MARGIN_X, 36f, headerRightPaint)
        canvas.drawText("Generated: $generatedFormatted", PAGE_WIDTH - MARGIN_X, 52f, headerRightPaint)
        y = 104f

        // --- 2. Client Information Card ---
        val infoTop = y
        val infoHeight = 116f
        val infoRect = RectF(MARGIN_X, infoTop, PAGE_WIDTH - MARGIN_X, infoTop + infoHeight)
        fillPaint.color = surfaceTint
        canvas.drawRoundRect(infoRect, 8f, 8f, fillPaint)
        strokePaint.color = borderLight
        canvas.drawRoundRect(infoRect, 8f, 8f, strokePaint)

        val col1X = MARGIN_X + 14f
        val col2X = MARGIN_X + 270f

        canvas.drawText("CLIENT / FIRM NAME", col1X, infoTop + 20f, labelPaint)
        canvas.drawText(ellipsize(client.firmName, valuePaint, 240f), col1X, infoTop + 36f, valuePaint)

        canvas.drawText("CONTACT PERSON", col1X, infoTop + 56f, labelPaint)
        canvas.drawText(ellipsize(client.personName, bodyPaint, 240f), col1X, infoTop + 72f, bodyPaint)

        canvas.drawText("LR NUMBER (TRANSPORT ID)", col1X, infoTop + 92f, labelPaint)
        canvas.drawText(
            ellipsize(client.lrNumber.ifBlank { "-" }, bodyPaint, 240f),
            col1X,
            infoTop + 106f,
            bodyPaint,
        )

        canvas.drawText("CLIENT REGISTERED DATE", col2X, infoTop + 20f, labelPaint)
        canvas.drawText(Formatters.formatDate(client.createdAt), col2X, infoTop + 36f, bodyPaint)

        canvas.drawText("CURRENT STATUS", col2X, infoTop + 56f, labelPaint)
        val badgeRect = RectF(col2X, infoTop + 61f, col2X + 94f, infoTop + 77f)
        fillPaint.color = statusColor
        canvas.drawRoundRect(badgeRect, 4f, 4f, fillPaint)
        val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 8f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(statusLabel, badgeRect.centerX(), badgeRect.centerY() + 3f, badgeTextPaint)

        y = infoTop + infoHeight + 20f

        // --- 3. Party Stock Summary KPI Boxes & Progress Bar ---
        val isSettledNil = client.lotsSent > 0 && client.pendingLots == 0
        val balanceDisplay = if (isSettledNil) "NIL" else Formatters.formatInt(client.pendingLots)
        val balanceColor = if (isSettledNil) green else amber

        canvas.drawText("PARTY STOCK SUMMARY", MARGIN_X, y, sectionTitlePaint)
        y += 10f

        val cardGap = 12f
        val cardWidth = (CONTENT_WIDTH - cardGap * 2) / 3f
        val cardHeight = 64f
        val metrics = listOf(
            Triple("INWARD THAN (LR)", Formatters.formatInt(client.lotsSent), navy),
            Triple("OUTWARD THAN (CH.)", Formatters.formatInt(client.lotsProcessed), green),
            Triple("CLOSING BALANCE", balanceDisplay, balanceColor),
        )
        metrics.forEachIndexed { idx, (title, countText, accentColor) ->
            val left = MARGIN_X + idx * (cardWidth + cardGap)
            val rect = RectF(left, y, left + cardWidth, y + cardHeight)
            fillPaint.color = Color.WHITE
            canvas.drawRoundRect(rect, 8f, 8f, fillPaint)
            strokePaint.color = borderLight
            canvas.drawRoundRect(rect, 8f, 8f, strokePaint)

            // Accent top bar
            fillPaint.color = accentColor
            canvas.drawRect(left + 1f, y + 1f, left + cardWidth - 1f, y + 5f, fillPaint)

            canvas.drawText(title, left + 12f, y + 24f, labelPaint)
            kpiValuePaint.color = accentColor
            canvas.drawText(countText, left + 12f, y + 50f, kpiValuePaint)
        }
        y += cardHeight + 14f

        val percent = (client.progressFraction * 100f).roundToInt()
        canvas.drawText(
            "Dispatch Progress: $percent% (${Formatters.formatInt(client.lotsProcessed)} of ${Formatters.formatInt(client.lotsSent)} Than dispatched)",
            MARGIN_X,
            y,
            bodyPaint,
        )
        y += 8f

        val barRect = RectF(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + 10f)
        fillPaint.color = trackGray
        canvas.drawRoundRect(barRect, 5f, 5f, fillPaint)
        val fillWidth = (CONTENT_WIDTH * client.progressFraction.coerceIn(0f, 1f))
        if (fillWidth > 0f) {
            val activeBarRect = RectF(MARGIN_X, y, MARGIN_X + fillWidth.coerceAtLeast(8f), y + 10f)
            fillPaint.color = statusColor
            canvas.drawRoundRect(activeBarRect, 5f, 5f, fillPaint)
        }
        y += 26f

        // --- 3a. Marka-Wise Two-Column Party Ledger Register (Inward LR | Outward Challan) ---
        if (ledgerEntries.isNotEmpty()) {
            data class MarkaLedgerBucket(
                val displayName: String,
                val entries: MutableList<LedgerEntryEntity> = mutableListOf(),
            )

            val bucketMap = linkedMapOf<String, MarkaLedgerBucket>()
            qualityLots.forEach { q ->
                val clean = q.qualityName.trim()
                if (clean.isNotEmpty()) {
                    bucketMap.putIfAbsent(clean.lowercase(Locale.ROOT), MarkaLedgerBucket(displayName = clean))
                }
            }
            ledgerEntries.forEach { entry ->
                val clean = entry.marka.trim().ifEmpty { "General" }
                val key = clean.lowercase(Locale.ROOT)
                val bucket = bucketMap.getOrPut(key) { MarkaLedgerBucket(displayName = clean) }
                bucket.entries.add(entry)
            }
            val markaBuckets = bucketMap.values.filter { it.entries.isNotEmpty() }

            if (markaBuckets.isNotEmpty()) {
                ensureSpace(108f)
                canvas.drawText(
                    "PARTY LEDGER REGISTER — MARKA-WISE (INWARD | OUTWARD)",
                    MARGIN_X,
                    y,
                    sectionTitlePaint,
                )
                y += 10f

                val halfWidthLeft = 252f
                val midX = MARGIN_X + halfWidthLeft
                val inDateW = 46f
                val inRefW = 156f

                val outDateW = 46f
                val outRefW = 121f
                val outBalW = 52f

                val subHeaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    textSize = 8.5f
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                }
                val markaStripPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = navy
                    textSize = 9f
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                }
                val markaStripRightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    textSize = 8.5f
                    textAlign = Paint.Align.RIGHT
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                }
                val smallCellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = slateText
                    textSize = 8f
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
                }
                val smallBoldRightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = slateText
                    textSize = 8f
                    textAlign = Paint.Align.RIGHT
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                }
                val colHeaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = navy
                    textSize = 7.5f
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                }
                val colHeaderRightPaint = Paint(colHeaderPaint).apply {
                    textAlign = Paint.Align.RIGHT
                }
                val tealOutward = Color.rgb(15, 76, 92)
                val markaBandFill = Color.rgb(224, 231, 255)

                fun drawTopInwardOutwardHeader() {
                    fillPaint.color = navy
                    canvas.drawRect(MARGIN_X, y, midX, y + 19f, fillPaint)
                    fillPaint.color = tealOutward
                    canvas.drawRect(midX, y, PAGE_WIDTH - MARGIN_X, y + 19f, fillPaint)
                    canvas.drawText("INWARD (L.R. / MAAL AAYA)", MARGIN_X + 6f, y + 13f, subHeaderPaint)
                    canvas.drawText("OUTWARD (CHALLAN DISPATCH)", midX + 6f, y + 13f, subHeaderPaint)
                    strokePaint.color = Color.WHITE
                    canvas.drawLine(midX, y, midX, y + 19f, strokePaint)
                    y += 19f
                }

                fun drawMarkaSectionHeader(markaLabel: String, markaBalText: String, markaIsNil: Boolean) {
                    // Split Marka header bar matching paper Khata: left "MARKA - AA" | right "MARKA - AA"
                    fillPaint.color = markaBandFill
                    canvas.drawRect(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + 19f, fillPaint)
                    strokePaint.color = navy
                    canvas.drawRect(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + 19f, strokePaint)
                    canvas.drawLine(midX, y, midX, y + 19f, strokePaint)

                    val cleanUpper = markaLabel.uppercase(Locale.ROOT)
                    canvas.drawText(
                        ellipsize("MARKA - $cleanUpper", markaStripPaint, halfWidthLeft - 14f),
                        MARGIN_X + 6f,
                        y + 13f,
                        markaStripPaint,
                    )
                    val outBalBadgeW = markaStripRightPaint.measureText(markaBalText) + 12f
                    canvas.drawText(
                        ellipsize("MARKA - $cleanUpper", markaStripPaint, (PAGE_WIDTH - MARGIN_X - midX) - outBalBadgeW - 10f),
                        midX + 6f,
                        y + 13f,
                        markaStripPaint,
                    )
                    markaStripRightPaint.color = if (markaIsNil) green else amber
                    canvas.drawText(markaBalText, PAGE_WIDTH - MARGIN_X - 6f, y + 13f, markaStripRightPaint)
                    y += 19f

                    // Column titles row
                    fillPaint.color = trackGray
                    canvas.drawRect(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + 17f, fillPaint)
                    strokePaint.color = borderLight
                    canvas.drawLine(MARGIN_X, y + 17f, PAGE_WIDTH - MARGIN_X, y + 17f, strokePaint)
                    canvas.drawLine(MARGIN_X, y, MARGIN_X, y + 17f, strokePaint)
                    canvas.drawLine(PAGE_WIDTH - MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + 17f, strokePaint)
                    strokePaint.color = navy
                    canvas.drawLine(midX, y, midX, y + 17f, strokePaint)

                    var lx = MARGIN_X + 5f
                    canvas.drawText("DATE", lx, y + 11.5f, colHeaderPaint)
                    lx += inDateW
                    canvas.drawText("L.R. NO.", lx, y + 11.5f, colHeaderPaint)
                    canvas.drawText("THAN", midX - 6f, y + 11.5f, colHeaderRightPaint)

                    var rx = midX + 6f
                    canvas.drawText("DATE", rx, y + 11.5f, colHeaderPaint)
                    rx += outDateW
                    canvas.drawText("CH. NO.", rx, y + 11.5f, colHeaderPaint)
                    canvas.drawText("THAN", PAGE_WIDTH - MARGIN_X - outBalW - 6f, y + 11.5f, colHeaderRightPaint)
                    canvas.drawText("BAL.", PAGE_WIDTH - MARGIN_X - 6f, y + 11.5f, colHeaderRightPaint)
                    y += 17f
                }

                markaBuckets.forEachIndexed { bucketIdx, bucket ->
                    val markaChronological = bucket.entries.sortedWith(
                        compareBy<LedgerEntryEntity> { it.entryDate }
                            .thenBy { if (it.entryType == LedgerEntryType.INWARD) 0 else 1 }
                            .thenBy { it.createdAt },
                    )
                    val runningBalanceByOutwardId = mutableMapOf<String, Int>()
                    var runningBal = 0
                    markaChronological.forEach { entry ->
                        if (entry.entryType == LedgerEntryType.INWARD) {
                            runningBal += entry.than
                        } else {
                            runningBal -= entry.than
                            runningBalanceByOutwardId[entry.id] = runningBal.coerceAtLeast(0)
                        }
                    }

                    val groupInward = bucket.entries
                        .filter { it.entryType == LedgerEntryType.INWARD }
                        .sortedWith(compareBy<LedgerEntryEntity> { it.entryDate }.thenBy { it.createdAt })
                    val groupOutward = bucket.entries
                        .filter { it.entryType == LedgerEntryType.OUTWARD }
                        .sortedWith(compareBy<LedgerEntryEntity> { it.entryDate }.thenBy { it.createdAt })

                    val markaInwardTotal = groupInward.sumOf { it.than }
                    val markaOutwardTotal = groupOutward.sumOf { it.than }
                    val markaBalance = (markaInwardTotal - markaOutwardTotal).coerceAtLeast(0)
                    val markaNil = markaInwardTotal > 0 && markaBalance == 0
                    val markaBalTag = if (markaNil) "NIL" else "Bal: ${Formatters.formatInt(markaBalance)}"

                    // Keep Inward|Outward banner + Marka banner + column header + at least 1 row together
                    val pageBeforeSection = pageNumber
                    ensureSpace(108f)
                    if (bucketIdx == 0 || pageNumber != pageBeforeSection) {
                        drawTopInwardOutwardHeader()
                    }
                    drawMarkaSectionHeader(
                        markaLabel = bucket.displayName,
                        markaBalText = markaBalTag,
                        markaIsNil = markaNil,
                    )

                    val rowCount = maxOf(1, groupInward.size, groupOutward.size)
                    for (i in 0 until rowCount) {
                        val inRow = groupInward.getOrNull(i)
                        val outRow = groupOutward.getOrNull(i)

                        val inRefLines = if (inRow != null) {
                            wrapText(inRow.refNumber.ifBlank { "—" }, smallCellPaint, inRefW - 6f)
                        } else emptyList()
                        val outRefLines = if (outRow != null) {
                            wrapText(outRow.refNumber.ifBlank { "—" }, smallCellPaint, outRefW - 6f)
                        } else emptyList()

                        val maxLines = maxOf(1, inRefLines.size, outRefLines.size)
                        val rowH = (maxLines * 11f) + 9f

                        if (y + rowH > PAGE_HEIGHT - BOTTOM_LIMIT) {
                            startNextPage()
                            drawTopInwardOutwardHeader()
                            drawMarkaSectionHeader(
                                markaLabel = "${bucket.displayName} (cont.)",
                                markaBalText = markaBalTag,
                                markaIsNil = markaNil,
                            )
                        }

                        if (i % 2 == 1) {
                            fillPaint.color = surfaceTint
                            canvas.drawRect(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + rowH, fillPaint)
                        }

                        strokePaint.color = borderLight
                        canvas.drawLine(MARGIN_X, y + rowH, PAGE_WIDTH - MARGIN_X, y + rowH, strokePaint)
                        canvas.drawLine(MARGIN_X, y, MARGIN_X, y + rowH, strokePaint)
                        canvas.drawLine(PAGE_WIDTH - MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + rowH, strokePaint)
                        strokePaint.color = navy
                        canvas.drawLine(midX, y, midX, y + rowH, strokePaint)

                        if (inRow != null) {
                            var lx = MARGIN_X + 5f
                            canvas.drawText(formatShortRegisterDate(inRow.entryDate), lx, y + 12f, smallCellPaint)
                            lx += inDateW
                            var ly = y + 12f
                            inRefLines.forEach { line ->
                                canvas.drawText(line, lx, ly, smallCellPaint)
                                ly += 11f
                            }
                            smallBoldRightPaint.color = navy
                            canvas.drawText(Formatters.formatInt(inRow.than), midX - 6f, y + 12f, smallBoldRightPaint)
                        }

                        if (outRow != null) {
                            var rx = midX + 6f
                            canvas.drawText(formatShortRegisterDate(outRow.entryDate), rx, y + 12f, smallCellPaint)
                            rx += outDateW
                            var ry = y + 12f
                            outRefLines.forEach { line ->
                                canvas.drawText(line, rx, ry, smallCellPaint)
                                ry += 11f
                            }
                            smallBoldRightPaint.color = green
                            canvas.drawText(
                                Formatters.formatInt(outRow.than),
                                PAGE_WIDTH - MARGIN_X - outBalW - 6f,
                                y + 12f,
                                smallBoldRightPaint,
                            )
                            val balValue = runningBalanceByOutwardId[outRow.id] ?: 0
                            smallBoldRightPaint.color = if (balValue == 0) green else amber
                            val balLabel = if (balValue == 0) "NIL" else Formatters.formatInt(balValue)
                            canvas.drawText(balLabel, PAGE_WIDTH - MARGIN_X - 6f, y + 12f, smallBoldRightPaint)
                        }

                        y += rowH
                    }

                    // Per-Marka Subtotal Row
                    ensureSpace(34f)
                    fillPaint.color = trackGray
                    canvas.drawRect(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + 20f, fillPaint)
                    strokePaint.color = navy
                    canvas.drawRect(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + 20f, strokePaint)
                    canvas.drawLine(midX, y, midX, y + 20f, strokePaint)

                    val totalLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = navy
                        textSize = 8f
                        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                    }
                    val totalRightPaint = Paint(totalLabelPaint).apply {
                        textAlign = Paint.Align.RIGHT
                    }
                    canvas.drawText(
                        ellipsize("TOTAL ${bucket.displayName} INWARD (${groupInward.size})", totalLabelPaint, halfWidthLeft - 72f),
                        MARGIN_X + 6f,
                        y + 13f,
                        totalLabelPaint,
                    )
                    canvas.drawText("${Formatters.formatInt(markaInwardTotal)} Than", midX - 6f, y + 13f, totalRightPaint)

                    val rightSubSummary = if (markaNil) "NIL" else "${Formatters.formatInt(markaBalance)}"
                    canvas.drawText(
                        ellipsize("OUTWARD (${groupOutward.size})", totalLabelPaint, 95f),
                        midX + 6f,
                        y + 13f,
                        totalLabelPaint,
                    )
                    totalRightPaint.color = green
                    canvas.drawText(
                        Formatters.formatInt(markaOutwardTotal),
                        PAGE_WIDTH - MARGIN_X - outBalW - 6f,
                        y + 13f,
                        totalRightPaint,
                    )
                    totalRightPaint.color = if (markaNil) green else amber
                    canvas.drawText(
                        rightSubSummary,
                        PAGE_WIDTH - MARGIN_X - 6f,
                        y + 13f,
                        totalRightPaint,
                    )
                    y += 30f
                }

                // Grand Closing Balance Strip across all Markas
                ensureSpace(34f)
                val totalInwardThan = ledgerEntries.filter { it.entryType == LedgerEntryType.INWARD }.sumOf { it.than }
                val totalOutwardThan = ledgerEntries.filter { it.entryType == LedgerEntryType.OUTWARD }.sumOf { it.than }
                val registerBalance = (totalInwardThan - totalOutwardThan).coerceAtLeast(0)
                val registerNil = totalInwardThan > 0 && registerBalance == 0

                val balRect = RectF(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + 24f)
                fillPaint.color = if (registerNil) Color.rgb(220, 252, 231) else Color.rgb(254, 243, 199)
                canvas.drawRoundRect(balRect, 5f, 5f, fillPaint)
                strokePaint.color = if (registerNil) green else amber
                canvas.drawRoundRect(balRect, 5f, 5f, strokePaint)
                val balTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (registerNil) green else Color.rgb(146, 64, 14)
                    textSize = 9.5f
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                }
                val balSummaryText = if (registerNil) {
                    "TOTAL CLOSING BALANCE: NIL (All Markas Settled · ${Formatters.formatInt(totalInwardThan)} Than)"
                } else {
                    "TOTAL CLOSING BALANCE: ${Formatters.formatInt(registerBalance)} Than Pending (In ${Formatters.formatInt(totalInwardThan)} · Out ${Formatters.formatInt(totalOutwardThan)})"
                }
                canvas.drawText(balSummaryText, MARGIN_X + 10f, y + 15.5f, balTextPaint)
                y += 36f
            }
        }

        // --- 3b. Marka / Quality-Wise Stock Breakdown Table ---
        if (qualityLots.isNotEmpty()) {
            ensureSpace(72f)
            canvas.drawText(
                "MARKA / QUALITY-WISE STOCK BREAKDOWN (${Formatters.formatInt(qualityLots.size)})",
                MARGIN_X,
                y,
                sectionTitlePaint,
            )
            y += 10f

            val qNameW = 205f
            val qSentW = 72f
            val qProcW = 82f
            val qPendW = 74f
            val qStatW = CONTENT_WIDTH - qNameW - qSentW - qProcW - qPendW

            fun drawQualityHeader() {
                fillPaint.color = navy
                canvas.drawRect(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + 22f, fillPaint)
                var qx = MARGIN_X + 6f
                canvas.drawText("MARKA / QUALITY", qx, y + 14f, tableHeaderPaint)
                qx += qNameW
                canvas.drawText("INWARD", qx, y + 14f, tableHeaderPaint)
                qx += qSentW
                canvas.drawText("OUTWARD", qx, y + 14f, tableHeaderPaint)
                qx += qProcW
                canvas.drawText("BALANCE", qx, y + 14f, tableHeaderPaint)
                qx += qPendW
                canvas.drawText("STATUS", qx, y + 14f, tableHeaderPaint)
                y += 22f
            }

            drawQualityHeader()
            qualityLots.forEachIndexed { idx, qLot ->
                val nameLines = wrapText(qLot.qualityName, tableCellPaint, qNameW - 10f)
                val rowH = (nameLines.size * 12f) + 12f
                if (y + rowH > PAGE_HEIGHT - BOTTOM_LIMIT) {
                    startNextPage()
                    drawQualityHeader()
                }
                if (idx % 2 == 1) {
                    fillPaint.color = surfaceTint
                    canvas.drawRect(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + rowH, fillPaint)
                }
                strokePaint.color = borderLight
                canvas.drawLine(MARGIN_X, y + rowH, PAGE_WIDTH - MARGIN_X, y + rowH, strokePaint)

                var ly = y + 14f
                nameLines.forEach { line ->
                    canvas.drawText(line, MARGIN_X + 6f, ly, tableCellPaint)
                    ly += 12f
                }
                var qx = MARGIN_X + 6f + qNameW
                canvas.drawText(Formatters.formatInt(qLot.lotsSent), qx, y + 14f, tableCellPaint)
                qx += qSentW
                canvas.drawText(Formatters.formatInt(qLot.lotsProcessed), qx, y + 14f, tableCellPaint)
                qx += qProcW
                val qBalText = if (qLot.lotsSent > 0 && qLot.pendingLots == 0) {
                    "NIL"
                } else {
                    Formatters.formatInt(qLot.pendingLots)
                }
                canvas.drawText(qBalText, qx, y + 14f, tableCellPaint)
                qx += qPendW
                val qStatusText = when (qLot.derivedStatus) {
                    ClientStatus.COMPLETED -> "Settled (NIL)"
                    ClientStatus.IN_PROGRESS -> "In progress"
                    ClientStatus.NOT_STARTED -> "Not started"
                }
                canvas.drawText(ellipsize(qStatusText, tableCellPaint, qStatW - 8f), qx, y + 14f, tableCellPaint)
                y += rowH
            }

            // Total summary row
            ensureSpace(24f)
            fillPaint.color = surfaceTint
            canvas.drawRect(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + 22f, fillPaint)
            strokePaint.color = navy
            canvas.drawLine(MARGIN_X, y + 22f, PAGE_WIDTH - MARGIN_X, y + 22f, strokePaint)
            val totalBoldPaint = Paint(tableCellPaint).apply {
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                color = navy
            }
            var tx = MARGIN_X + 6f
            canvas.drawText("TOTAL", tx, y + 14f, totalBoldPaint)
            tx += qNameW
            canvas.drawText(Formatters.formatInt(client.lotsSent), tx, y + 14f, totalBoldPaint)
            tx += qSentW
            canvas.drawText(Formatters.formatInt(client.lotsProcessed), tx, y + 14f, totalBoldPaint)
            tx += qProcW
            canvas.drawText(balanceDisplay, tx, y + 14f, totalBoldPaint)
            tx += qPendW
            canvas.drawText("$percent%", tx, y + 14f, totalBoldPaint)
            y += 34f
        }

        // --- 4. Lot Processing & Audit History Table ---
        canvas.drawText("LOT ACTIVITY & CONFIRMATION LOG (${Formatters.formatInt(logs.size)})", MARGIN_X, y, sectionTitlePaint)
        y += 10f

        val colDateW = 108f
        val colActionW = 112f
        val colChangeW = 120f
        val colNoteW = CONTENT_WIDTH - colDateW - colActionW - colChangeW

        fun drawTableHeader() {
            fillPaint.color = navy
            canvas.drawRect(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + 22f, fillPaint)
            var cx = MARGIN_X + 6f
            canvas.drawText("DATE & TIME", cx, y + 14f, tableHeaderPaint)
            cx += colDateW
            canvas.drawText("ACTION", cx, y + 14f, tableHeaderPaint)
            cx += colActionW
            canvas.drawText("OLD → NEW", cx, y + 14f, tableHeaderPaint)
            cx += colChangeW
            canvas.drawText("REMARKS / NOTE", cx, y + 14f, tableHeaderPaint)
            y += 22f
        }

        if (logs.isEmpty()) {
            val emptyRect = RectF(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + 34f)
            fillPaint.color = surfaceTint
            canvas.drawRoundRect(emptyRect, 6f, 6f, fillPaint)
            strokePaint.color = borderLight
            canvas.drawRoundRect(emptyRect, 6f, 6f, strokePaint)
            canvas.drawText("No lot activity has been logged for this client yet.", MARGIN_X + 12f, y + 21f, bodyPaint)
            y += 48f
        } else {
            drawTableHeader()
            logs.forEachIndexed { index, log ->
                val dateLines = wrapText(Formatters.formatDateTime(log.timestamp), tableCellPaint, colDateW - 10f)
                val actionLines = wrapText(formatActionLabel(log.action), tableCellPaint, colActionW - 10f)
                val changeLines = wrapText(formatChangeValue(log), tableCellPaint, colChangeW - 10f)
                val noteLines = wrapText(log.note?.takeIf { it.isNotBlank() } ?: "—", tableCellPaint, colNoteW - 10f)

                val maxLines = maxOf(dateLines.size, actionLines.size, changeLines.size, noteLines.size)
                val rowHeight = (maxLines * 12f) + 12f

                if (y + rowHeight > PAGE_HEIGHT - BOTTOM_LIMIT) {
                    startNextPage()
                    drawTableHeader()
                }

                if (index % 2 == 1) {
                    fillPaint.color = surfaceTint
                    canvas.drawRect(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + rowHeight, fillPaint)
                }
                strokePaint.color = borderLight
                canvas.drawLine(MARGIN_X, y + rowHeight, PAGE_WIDTH - MARGIN_X, y + rowHeight, strokePaint)

                fun drawLines(lines: List<String>, startX: Float) {
                    var ly = y + 14f
                    lines.forEach { line ->
                        canvas.drawText(line, startX, ly, tableCellPaint)
                        ly += 12f
                    }
                }

                var cx = MARGIN_X + 6f
                drawLines(dateLines, cx)
                cx += colDateW
                drawLines(actionLines, cx)
                cx += colActionW
                drawLines(changeLines, cx)
                cx += colChangeW
                drawLines(noteLines, cx)

                y += rowHeight
            }
            y += 22f
        }

        // --- 5. Client Confirmation & Sign-Off Block ---
        val signOffHeight = 136f
        ensureSpace(signOffHeight)

        val signRect = RectF(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + signOffHeight)
        fillPaint.color = surfaceTint
        canvas.drawRoundRect(signRect, 8f, 8f, fillPaint)
        strokePaint.color = borderLight
        canvas.drawRoundRect(signRect, 8f, 8f, strokePaint)

        canvas.drawText("CLIENT CONFIRMATION & SIGN-OFF", MARGIN_X + 14f, y + 22f, sectionTitlePaint)
        val declaration = "I confirm that the above party ledger statement (${Formatters.formatInt(client.lotsSent)} Than inward, " +
            "${Formatters.formatInt(client.lotsProcessed)} Than outward, balance $balanceDisplay) " +
            "for ${client.firmName} has been reviewed and verified."
        val declLines = wrapText(declaration, bodyPaint, CONTENT_WIDTH - 28f)
        var dy = y + 38f
        declLines.forEach { line ->
            canvas.drawText(line, MARGIN_X + 14f, dy, bodyPaint)
            dy += 13f
        }

        val sigLineY = y + signOffHeight - 36f
        val halfW = (CONTENT_WIDTH - 52f) / 2f
        val leftSigX = MARGIN_X + 14f
        val rightSigX = leftSigX + halfW + 24f

        strokePaint.color = slateText
        canvas.drawLine(leftSigX, sigLineY, leftSigX + halfW, sigLineY, strokePaint)
        canvas.drawText("Authorized Factory Signatory & Date", leftSigX, sigLineY + 14f, labelPaint)

        canvas.drawLine(rightSigX, sigLineY, rightSigX + halfW, sigLineY, strokePaint)
        canvas.drawText("Client Confirmation (${ellipsize(client.personName, labelPaint, halfW - 110f)}) & Date", rightSigX, sigLineY + 14f, labelPaint)

        drawFooter(canvas, pageNumber)
        document.finishPage(currentPage)
    }

    private fun formatActionLabel(action: AuditAction): String = when (action) {
        AuditAction.CLIENT_CREATED -> "Client Created"
        AuditAction.CLIENT_EDITED -> "Client Edited"
        AuditAction.LOTS_SENT_CHANGED -> "Lots Sent Updated"
        AuditAction.LOTS_PROCESSED_CHANGED -> "Lots Processed"
        AuditAction.CLIENT_DELETED -> "Client Deleted"
    }

    private fun formatChangeValue(log: AuditLogEntity): String {
        val oldVal = log.oldValue?.takeIf { it.isNotBlank() }
        val newVal = log.newValue?.takeIf { it.isNotBlank() }
        return when {
            oldVal != null && newVal != null -> "$oldVal → $newVal"
            newVal != null -> newVal
            oldVal != null -> oldVal
            else -> "—"
        }
    }

    private fun ellipsize(text: String, paint: Paint, maxWidth: Float): String {
        val safeWidth = maxWidth.coerceAtLeast(24f)
        if (paint.measureText(text) <= safeWidth) return text
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + "…") > safeWidth) {
            end--
        }
        return text.substring(0, end) + "…"
    }

    private fun wrapText(text: String, paint: Paint, maxWidth: Float): List<String> {
        val cleaned = text.replace("\r\n", "\n").replace("\r", "\n")
        val result = mutableListOf<String>()
        cleaned.split("\n").forEach { paragraph ->
            if (paragraph.isBlank()) {
                result.add("")
                return@forEach
            }
            val words = paragraph.split(Regex("\\s+"))
            var current = ""
            words.forEach { word ->
                val candidate = if (current.isEmpty()) word else "$current $word"
                if (paint.measureText(candidate) <= maxWidth) {
                    current = candidate
                } else {
                    if (current.isNotEmpty()) {
                        result.add(current)
                    }
                    // Break ultra-long unbroken tokens safely
                    if (paint.measureText(word) > maxWidth) {
                        var sliceStart = 0
                        while (sliceStart < word.length) {
                            var sliceEnd = word.length
                            while (sliceEnd > sliceStart + 1 &&
                                paint.measureText(word.substring(sliceStart, sliceEnd)) > maxWidth
                            ) {
                                sliceEnd--
                            }
                            result.add(word.substring(sliceStart, sliceEnd))
                            sliceStart = sliceEnd
                        }
                        current = ""
                    } else {
                        current = word
                    }
                }
            }
            if (current.isNotEmpty()) {
                result.add(current)
            }
        }
        return result.ifEmpty { listOf("—") }
    }

    private fun formatShortRegisterDate(epochMillis: Long): String =
        REGISTER_DATE_FORMATTER.format(
            Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()),
        )

    companion object {
        private const val EXPORTS_DIR = "exports"
        private const val PAGE_WIDTH = 595 // A4 width in PostScript points (72 dpi)
        private const val PAGE_HEIGHT = 842 // A4 height in PostScript points
        private const val MARGIN_X = 36f
        private const val CONTENT_WIDTH = PAGE_WIDTH - (MARGIN_X * 2)
        private const val BOTTOM_LIMIT = 54f
        private val REF_DATE_FORMATTER: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyyMMdd", Locale.US)
        private val REGISTER_DATE_FORMATTER: DateTimeFormatter =
            DateTimeFormatter.ofPattern("d.M.yy", Locale.US)
    }
}

fun createPdfShareIntent(
    uri: Uri,
    firmName: String,
    fileName: String = "Client_Confirmation.pdf",
    chooserTitle: String = "Share Client Confirmation PDF",
): Intent {
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "application/pdf"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, "Lot Confirmation Report — $firmName")
        putExtra(
            Intent.EXTRA_TEXT,
            "Please review the attached Factory Audit lot confirmation PDF for $firmName.",
        )
        clipData = ClipData.newRawUri(fileName, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    return Intent.createChooser(sendIntent, chooserTitle).apply {
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
