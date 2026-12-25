package com.example.diagnostics

/**
 * Classifies raw network, parser, and core errors into structured user-friendly categories
 * with concrete next steps.
 */
object ErrorAnalyzer {

    data class ErrorInsight(
        val code: String,
        val titleEn: String,
        val titleFa: String,
        val hintEn: String,
        val hintFa: String
    )

    fun analyze(rawError: String?): ErrorInsight {
        val msg = rawError.orEmpty().lowercase()
        return when {
            msg.contains("libconcord") || msg.contains("native") -> ErrorInsight(
                code = "CORE_MISSING",
                titleEn = "Native Core Missing",
                titleFa = "هسته بومی یافت نشد",
                hintEn = "Compile and package libconcord.so under app/src/main/jniLibs/<abi>/ for live encrypted tunneling.",
                hintFa = "برای اتصال تونل واقعی، فایل libconcord.so را در مسیر jniLibs بسته‌بندی کنید."
            )
            msg.contains("ssrf") || msg.contains("https") -> ErrorInsight(
                code = "SOURCE_BLOCKED",
                titleEn = "Source Rejected by Security Policy",
                titleFa = "منبع توسط سیاست امنیتی مسدود شد",
                hintEn = "Use a public HTTPS subscription URL that does not resolve to local or private IP ranges.",
                hintFa = "از یک آدرس HTTPS عمومی استفاده کنید که به IP داخلی اشاره نکند."
            )
            msg.contains("unknownhost") || msg.contains("dns") -> ErrorInsight(
                code = "DNS_FAILURE",
                titleEn = "DNS Resolution Failed",
                titleFa = "خطا در ترجمه DNS",
                hintEn = "Check internet access or switch primary DNS resolver in Advanced settings.",
                hintFa = "اتصال اینترنت را بررسی کنید یا سرور DNS را در تنظیمات پیشرفته تغییر دهید."
            )
            msg.contains("timeout") || msg.contains("sockettimeout") -> ErrorInsight(
                code = "TIMEOUT",
                titleEn = "Connection Timed Out",
                titleFa = "زمان اتصال به پایان رسید",
                hintEn = "Try another server, increase connection timeout, or check firewall restrictions.",
                hintFa = "سرور دیگری را امتحان کنید یا زمان انتظار اتصال را افزایش دهید."
            )
            msg.contains("http 401") || msg.contains("http 403") -> ErrorInsight(
                code = "AUTH_DENIED",
                titleEn = "Subscription Access Denied",
                titleFa = "دسترسی به اشتراک رد شد",
                hintEn = "Verify the subscription URL or token has not expired.",
                hintFa = "مطمئن شوید لینک اشتراک یا توکن منقضی نشده است."
            )
            msg.contains("http 404") -> ErrorInsight(
                code = "NOT_FOUND",
                titleEn = "Subscription Not Found",
                titleFa = "آدرس اشتراک پیدا نشد",
                hintEn = "Check for typos or update the URL in Sources.",
                hintFa = "آدرس را در بخش منابع بررسی یا ویرایش کنید."
            )
            else -> ErrorInsight(
                code = "GENERIC",
                titleEn = "Operation Error",
                titleFa = "خطای عملیات",
                hintEn = if (rawError.isNullOrBlank()) "Run Diagnostics to inspect network & core state." else rawError,
                hintFa = if (rawError.isNullOrBlank()) "برای بررسی دقیق‌تر، آزمون تشخیصی را اجرا کنید." else rawError
            )
        }
    }
}
