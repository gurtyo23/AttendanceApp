package com.example.attendance

import android.os.Handler
import android.os.Looper
import fi.iki.elonen.NanoHTTPD
import org.json.JSONObject
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/**
 * سرور کوچکی که روی گوشی استاد اجرا میشه.
 * دانشجوها با یک درخواست POST به آدرس /attend حضورشون رو ثبت می‌کنن.
 * منطق ثبت حضور داخل CourseState هست و روی ترد اصلی اجرا میشه.
 */
class AttendanceServer(
    port: Int,
    private val onRegister: (studentId: String, name: String, deviceId: String) -> Pair<Boolean, String>
) : NanoHTTPD(port) {

    override fun serve(session: IHTTPSession): Response {
        if (session.method != Method.POST || session.uri != "/attend") {
            return reply(Response.Status.NOT_FOUND, false, "آدرس نامعتبر است")
        }

        val body: String = try {
            val files = HashMap<String, String>()
            session.parseBody(files)
            files["postData"] ?: ""
        } catch (e: Exception) {
            return reply(Response.Status.BAD_REQUEST, false, "درخواست نامعتبر است")
        }

        val json = try {
            JSONObject(body)
        } catch (e: Exception) {
            return reply(Response.Status.BAD_REQUEST, false, "داده‌ی ارسالی نامعتبر است")
        }

        val studentId = json.optString("studentId").trim()
        val name = json.optString("name").trim()
        val deviceId = json.optString("deviceId").trim()

        if (studentId.isEmpty() || name.isEmpty() || deviceId.isEmpty()) {
            return reply(Response.Status.BAD_REQUEST, false, "همه‌ی فیلدها باید پر باشن")
        }

        return try {
            val (ok, message) = runOnMain { onRegister(studentId, name, deviceId) }
            reply(if (ok) Response.Status.OK else Response.Status.CONFLICT, ok, message)
        } catch (e: Exception) {
            reply(Response.Status.INTERNAL_ERROR, false, "خطای داخلی سرور")
        }
    }

    private fun <T> runOnMain(block: () -> T): T {
        if (Looper.myLooper() == Looper.getMainLooper()) return block()
        val task = FutureTask<T> { block() }
        Handler(Looper.getMainLooper()).post(task)
        return task.get(5, TimeUnit.SECONDS)
    }

    private fun reply(status: Response.Status, ok: Boolean, message: String): Response {
        val body = JSONObject().put("ok", ok).put("message", message).toString()
        return newFixedLengthResponse(status, "application/json; charset=utf-8", body)
    }
}
