package com.example.attendance

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.OutputStream
import java.math.BigDecimal
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * خواندن و نوشتن فایل .xlsx بدون هیچ کتابخونه‌ی خارجی.
 * فقط شیت اول خونده میشه و همه‌چیز به صورت متن (String) برمی‌گرده.
 */
object Xlsx {

    // ───────────── خواندن ─────────────

    fun read(input: InputStream): List<List<String>> {
        var sharedBytes: ByteArray? = null
        val sheets = HashMap<Int, ByteArray>()

        ZipInputStream(input).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val name = entry.name
                if (name == "xl/sharedStrings.xml") {
                    sharedBytes = zip.readBytes()
                } else if (name.startsWith("xl/worksheets/sheet") && name.endsWith(".xml")) {
                    val n = name.removePrefix("xl/worksheets/sheet").removeSuffix(".xml").toIntOrNull()
                    if (n != null) sheets[n] = zip.readBytes()
                }
                entry = zip.nextEntry
            }
        }

        val sheetBytes = sheets.toSortedMap().values.firstOrNull()
            ?: throw IllegalArgumentException("فایل اکسل معتبر نیست (فقط .xlsx پشتیبانی میشه)")
        val strings = sharedBytes?.let { parseSharedStrings(it) } ?: emptyList()
        return parseSheet(sheetBytes, strings)
    }

    private fun parseSharedStrings(bytes: ByteArray): List<String> {
        val result = ArrayList<String>()
        val p = Xml.newPullParser()
        p.setInput(ByteArrayInputStream(bytes), "UTF-8")

        var sb: StringBuilder? = null
        var inT = false
        var inPhonetic = false

        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            when (ev) {
                XmlPullParser.START_TAG -> when (p.name) {
                    "si" -> sb = StringBuilder()
                    "rPh" -> inPhonetic = true
                    "t" -> inT = true
                }
                XmlPullParser.TEXT -> if (inT && !inPhonetic) sb?.append(p.text)
                XmlPullParser.END_TAG -> when (p.name) {
                    "t" -> inT = false
                    "rPh" -> inPhonetic = false
                    "si" -> {
                        result.add(sb?.toString() ?: "")
                        sb = null
                    }
                }
            }
            ev = p.next()
        }
        return result
    }

    private fun parseSheet(bytes: ByteArray, strings: List<String>): List<List<String>> {
        val rows = ArrayList<List<String>>()
        val p = Xml.newPullParser()
        p.setInput(ByteArrayInputStream(bytes), "UTF-8")

        var row = ArrayList<String>()
        var nextCol = 0
        var col = 0
        var type = ""
        val value = StringBuilder()
        var inValue = false

        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            when (ev) {
                XmlPullParser.START_TAG -> when (p.name) {
                    "row" -> {
                        row = ArrayList()
                        nextCol = 0
                    }
                    "c" -> {
                        val ref = p.getAttributeValue(null, "r")
                        col = if (ref != null) colIndex(ref) else nextCol
                        type = p.getAttributeValue(null, "t") ?: ""
                        value.setLength(0)
                    }
                    "v", "t" -> inValue = true
                }
                XmlPullParser.TEXT -> if (inValue) value.append(p.text)
                XmlPullParser.END_TAG -> when (p.name) {
                    "v", "t" -> inValue = false
                    "c" -> {
                        val text = when (type) {
                            "s" -> strings.getOrElse(value.toString().trim().toIntOrNull() ?: -1) { "" }
                            "inlineStr", "str" -> value.toString()
                            "b" -> value.toString().trim()
                            "e" -> ""
                            else -> normalizeNumber(value.toString())
                        }
                        while (row.size < col) row.add("")
                        if (row.size == col) row.add(text) else row[col] = text
                        nextCol = col + 1
                    }
                    "row" -> rows.add(row)
                }
            }
            ev = p.next()
        }
        return rows
    }

    /** مثلاً AB12 ← 27 (از صفر شروع میشه) */
    private fun colIndex(ref: String): Int {
        var n = 0
        for (ch in ref) {
            if (ch in 'A'..'Z') n = n * 26 + (ch - 'A' + 1) else break
        }
        return n - 1
    }

    /** شماره‌ی دانشجویی که اکسل به صورت عدد ذخیره کرده (مثلاً 4.0012E9) رو به متن درست تبدیل می‌کنه */
    private fun normalizeNumber(s: String): String {
        val t = s.trim()
        if (t.isEmpty()) return t
        return try {
            val bd = BigDecimal(t).stripTrailingZeros()
            if (bd.scale() <= 0) bd.toBigInteger().toString() else bd.toPlainString()
        } catch (e: Exception) {
            t
        }
    }

    // ───────────── نوشتن ─────────────

    fun write(out: OutputStream, rows: List<List<String>>) {
        ZipOutputStream(out).use { zip ->
            fun put(name: String, content: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            put("[Content_Types].xml", CONTENT_TYPES)
            put("_rels/.rels", ROOT_RELS)
            put("xl/workbook.xml", WORKBOOK)
            put("xl/_rels/workbook.xml.rels", WORKBOOK_RELS)
            put("xl/worksheets/sheet1.xml", sheetXml(rows))
        }
    }

    private fun sheetXml(rows: List<List<String>>): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        // راست‌به‌چپ برای فارسی
        sb.append("""<sheetViews><sheetView rightToLeft="1" workbookViewId="0"/></sheetViews>""")
        sb.append("<sheetData>")
        rows.forEachIndexed { r, row ->
            sb.append("""<row r="${r + 1}">""")
            row.forEachIndexed { c, cell ->
                if (cell.isNotEmpty()) {
                    // inlineStr یعنی همه‌چیز متن؛ صفر اول شماره دانشجویی‌ها حفظ میشه
                    sb.append("""<c r="${colName(c)}${r + 1}" t="inlineStr"><is><t xml:space="preserve">${esc(cell)}</t></is></c>""")
                }
            }
            sb.append("</row>")
        }
        sb.append("</sheetData></worksheet>")
        return sb.toString()
    }

    private fun colName(index: Int): String {
        var n = index
        val sb = StringBuilder()
        while (n >= 0) {
            sb.insert(0, 'A' + n % 26)
            n = n / 26 - 1
        }
        return sb.toString()
    }

    private fun esc(s: String): String =
        s.filter { it.code >= 32 || it == '\n' || it == '\t' }
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")

    private const val CONTENT_TYPES =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
            """<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""" +
            """<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""" +
            """<Default Extension="xml" ContentType="application/xml"/>""" +
            """<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""" +
            """<Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""" +
            """</Types>"""

    private const val ROOT_RELS =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
            """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
            """<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>""" +
            """</Relationships>"""

    private const val WORKBOOK =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
            """<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""" +
            """<sheets><sheet name="Attendance" sheetId="1" r:id="rId1"/></sheets></workbook>"""

    private const val WORKBOOK_RELS =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
            """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
            """<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>""" +
            """</Relationships>"""
}
