package com.example.presentation.viewmodel

import retrofit2.HttpException
import java.io.IOException

/**
 * تحويل أخطاء رفع الإصلاح إلى عربية بسيطة، كل خطأ بخطوة تالية واحدة.
 * لا تُعرض رسالة الخادم الخام ولا أي سر.
 */
internal fun mapFixUploadError(error: Throwable?): String {
    if (error == null) return "تعذر رفع الإصلاح الآن. حاول مرة أخرى."
    val causes = generateSequence(error) { it.cause }.toList()
    val http = causes.filterIsInstance<HttpException>().firstOrNull()
    if (http != null) {
        return when (http.code()) {
            401, 403 ->
                "مفتاح ربط GitHub مرفوض أو لا يملك صلاحية الرفع. " +
                    "الخطوة التالية: أعد ربط GitHub بمفتاح جديد يسمح بالكتابة في هذا المستودع."
            404 ->
                "لم نجد المستودع المرتبط أو ملف الإصلاح فيه. " +
                    "الخطوة التالية: تأكد من ربط المستودع الصحيح بهذا التطبيق ثم حاول مرة أخرى."
            422 ->
                "رفض GitHub إنشاء الفرع أو طلب الدمج، وربما رُفع هذا الإصلاح من قبل. " +
                    "الخطوة التالية: افتح مستودعك في GitHub وتأكد، ثم أعد توليد الإصلاح إن لزم."
            in 500..599 ->
                "GitHub لا يرد الآن. الخطوة التالية: انتظر قليلاً ثم حاول مرة أخرى."
            else ->
                "تعذر رفع الإصلاح الآن. الخطوة التالية: حاول مرة أخرى، وإن تكرر أعد ربط GitHub."
        }
    }
    if (causes.any { it is IOException }) {
        return "لا اتصال الآن، فلم يُرفع شيء. " +
            "الخطوة التالية: تأكد من اتصالك ثم اضغط الرفع مرة أخرى."
    }
    val message = causes.mapNotNull { it.message }.joinToString(" ")
    return when {
        "not linked" in message || "غير مرتبط" in message || "ربط مستودع" in message ->
            "لا مستودع مرتبط بهذا التطبيق بعد. " +
                "الخطوة التالية: اربط GitHub واختر مستودع تطبيقك، ثم ارفع الإصلاح."
        "token is missing" in message || "decrypt" in message ->
            "مفتاح ربط GitHub غير صالح على هذا الهاتف. " +
                "الخطوة التالية: أعد ربط GitHub بمفتاح جديد."
        "already been created" in message || "منشور مسبقاً" in message ->
            "هذا الإصلاح رُفع للمراجعة من قبل. " +
                "الخطوة التالية: افتح رابط طلب الدمج في البطاقة لمتابعته."
        "تغير ملف المصدر" in message ->
            "تغيّر ملف المصدر في مستودعك منذ اقتراح الإصلاح، فلم نرفع شيئاً حتى لا نستبدل عملاً أحدث. " +
                "الخطوة التالية: اقترح إصلاحاً جديداً ثم ارفعه."
        "لا يحتوي على ملف أصلي" in message ->
            "هذا المقترح شرح فقط ولا يحمل ملفاً كاملاً للرفع. " +
                "الخطوة التالية: اربط GitHub بمستودعك ثم اقترح إصلاحاً جديداً."
        else ->
            "تعذر رفع الإصلاح الآن ولم يُرفع شيء. " +
                "الخطوة التالية: حاول مرة أخرى، وإن تكرر أعد ربط GitHub."
    }
}
