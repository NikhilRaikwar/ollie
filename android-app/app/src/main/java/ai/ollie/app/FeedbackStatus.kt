package ai.ollie.app

internal object FeedbackStatus {
    fun explain(status: Int?, detail: String?): String = when (status) {
        422 -> "Check your message. Use between 5 and 1,500 characters."
        429 -> "Too many messages. Try again later."
        503 -> if (detail == "Feedback is not configured yet.")
            "Not sent. Direct email isn’t set up yet. You can send it using your email app."
            else "Feedback service unavailable. Your message is still here."
        401, 403 -> "The service declined this request. You can use your email app."
        502 -> if (detail == "Email provider declined feedback.")
            "The email service declined delivery. You can use your email app."
            else "Delivery is uncertain. Retry here to avoid sending a duplicate."
        else -> "Connection interrupted. Your message is still here. Retry to check delivery."
    }
}
