package com.example.attendance

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

const val SUMMARY_HEADER = "تعداد حضور"

data class Student(val id: String, val name: String)

/**
 * تمام اطلاعات کلاس: دانشجوها، جلسه‌ها و حضور و غیاب.
 * ذخیره‌ی دائمی با فایل اکسل انجام میشه (ایمپورت / خروجی).
 */
class CourseState {
    val students = mutableStateListOf<Student>()
    val sessions = mutableStateListOf("جلسه 1")

    // کلید: "شماره دانشجویی#شماره جلسه" ← true یعنی حاضر
    private val marks = mutableStateMapOf<String, Boolean>()

    /** جلسه‌ای که استاد الان روی صفحه انتخاب کرده (برای دیدن/ویرایش) */
    var selected by mutableStateOf(0)

    /** جلسه‌ای که ثبت آنلاین دانشجوها برایش فعاله؛ -1 یعنی هیچ‌کدوم */
    var openSession by mutableStateOf(-1)

    /** اگه لیست دانشجوها از اکسل اومده باشه، فقط همون‌ها اجازه‌ی ثبت حضور دارن */
    var rosterImported by mutableStateOf(false)

    // کلید: "شماره جلسه|deviceId" ← شماره دانشجویی صاحب اون گوشی در اون جلسه
    private val deviceLog = HashMap<String, String>()

    private fun key(id: String, session: Int) = "$id#$session"

    fun isPresent(id: String, session: Int): Boolean = marks[key(id, session)] == true

    fun presentCount(session: Int): Int = students.count { isPresent(it.id, session) }

    /** تغییر دستی حضور (برای هر جلسه‌ای، حتی جلسه‌های قبل) */
    fun setPresent(id: String, session: Int, present: Boolean) {
        marks[key(id, session)] = present
        if (!present) {
            // اگه حضور برداشته شد، اون گوشی دوباره آزاد میشه
            deviceLog.entries.removeAll { it.key.startsWith("$session|") && it.value == id }
        }
    }

    fun addSession() {
        sessions.add("جلسه ${sessions.size + 1}")
        selected = sessions.lastIndex
    }

    /** ثبت حضور آنلاین از طرف دانشجو. خروجی: (موفق؟، پیام) */
    fun register(studentId: String, name: String, deviceId: String): Pair<Boolean, String> {
        val s = openSession
        if (s < 0) return false to "ثبت حضور الان فعال نیست"

        var student = students.firstOrNull { it.id == studentId }
        if (student == null) {
            if (rosterImported) return false to "شماره دانشجویی در لیست کلاس نیست"
            student = Student(studentId, name)
            students.add(student)
        }

        if (isPresent(student.id, s)) return true to "حضور شما قبلاً ثبت شده بود"

        val deviceKey = "$s|$deviceId"
        val owner = deviceLog[deviceKey]
        if (owner != null && owner != student.id) {
            return false to "از این گوشی قبلاً برای دانشجوی دیگری حضور ثبت شده"
        }

        deviceLog[deviceKey] = student.id
        marks[key(student.id, s)] = true
        return true to "حضور شما در ${sessions[s]} ثبت شد ✓"
    }

    // ───────────── اکسل ─────────────

    /**
     * فرمت فایل:
     *  ردیف اول: عنوان‌ها. ستون A شماره دانشجویی، ستون B نام، از ستون C به بعد هر ستون یک جلسه.
     *  خونه‌ی جلسه: ✓ یا 1 یا «حاضر» یعنی حاضر، هر چیز دیگه یا خالی یعنی غایب.
     *  اگه فایل عنوان نداشت و از همون ردیف اول دانشجوها شروع شده، اون هم پشتیبانی میشه.
     */
    fun importRows(allRows: List<List<String>>) {
        val rows = allRows.filter { r -> r.any { it.isNotBlank() } }
        if (rows.isEmpty()) throw IllegalArgumentException("فایل خالی است")

        val first = rows[0]
        val firstCell = first.getOrNull(0)?.trim().orEmpty()
        val hasHeader = !(firstCell.isNotEmpty() && firstCell.all { it.isDigit() })

        val header = if (hasHeader) first else emptyList()
        val dataRows = if (hasHeader) rows.drop(1) else rows
        val sessionCols = (2 until header.size).filter {
            header[it].isNotBlank() && header[it].trim() != SUMMARY_HEADER
        }

        val newStudents = ArrayList<Student>()
        val newMarks = HashMap<String, Boolean>()
        val seen = HashSet<String>()

        for (r in dataRows) {
            val id = r.getOrNull(0)?.trim().orEmpty()
            if (id.isEmpty() || !seen.add(id)) continue
            newStudents.add(Student(id, r.getOrNull(1)?.trim().orEmpty()))
            sessionCols.forEachIndexed { s, col ->
                if (isPresentMark(r.getOrNull(col).orEmpty())) newMarks[key(id, s)] = true
            }
        }
        if (newStudents.isEmpty()) throw IllegalArgumentException("هیچ دانشجویی در فایل پیدا نشد")

        students.clear()
        students.addAll(newStudents)
        marks.clear()
        marks.putAll(newMarks)
        sessions.clear()
        if (sessionCols.isEmpty()) sessions.add("جلسه 1") else sessionCols.forEach { sessions.add(header[it].trim()) }
        deviceLog.clear()
        selected = 0
        openSession = -1
        rosterImported = true
    }

    fun exportRows(): List<List<String>> {
        val out = ArrayList<List<String>>()
        out.add(listOf("شماره دانشجویی", "نام و نام خانوادگی") + sessions + SUMMARY_HEADER)
        for (st in students) {
            val row = ArrayList<String>()
            row.add(st.id)
            row.add(st.name)
            var count = 0
            for (s in sessions.indices) {
                if (isPresent(st.id, s)) {
                    row.add("✓")
                    count++
                } else {
                    row.add("✗")
                }
            }
            row.add(count.toString())
            out.add(row)
        }
        return out
    }
}

private fun isPresentMark(value: String): Boolean {
    val v = value.trim()
    return v == "✓" || v == "✔" || v == "1" || v == "حاضر" ||
        v.equals("p", ignoreCase = true) || v.equals("true", ignoreCase = true)
}
