package com.mytube.app.domain

import org.schabi.newpipe.extractor.exceptions.AccountTerminatedException
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ContentNotSupportedException
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException
import org.schabi.newpipe.extractor.exceptions.PaidContentException
import org.schabi.newpipe.extractor.exceptions.PrivateContentException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException
import org.schabi.newpipe.extractor.exceptions.YoutubeMusicPremiumContentException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** Errors the UI knows how to explain. */
sealed interface AppError {
    data object NoInternet : AppError
    data class Unavailable(val reason: String) : AppError
    data object AgeRestricted : AppError
    /** YouTube is asking for a captcha / "confirm you're not a bot". Usually temporary. */
    data object Blocked : AppError
    /** YouTube changed its pages and the extractor can no longer read them. */
    data class ExtractorBroken(val detail: String?) : AppError
    data class Unknown(val detail: String?) : AppError
}

class AppException(val error: AppError, cause: Throwable? = null) : Exception(error.toString(), cause)

/**
 * Maps any throwable coming from NewPipeExtractor, OkHttp or Media3 to an [AppError].
 * [isOnline] lets an IOException be reported as "no internet" when the device is offline.
 */
fun Throwable.toAppError(isOnline: Boolean = true): AppError {
    if (this is AppException) return error
    val chain = generateSequence(this) { it.cause?.takeIf { cause -> cause !== it } }.take(10).toList()

    chain.firstOrNull { it is AgeRestrictedContentException }?.let { return AppError.AgeRestricted }
    chain.firstOrNull { it is ReCaptchaException || it is SignInConfirmNotBotException }?.let { return AppError.Blocked }
    chain.firstOrNull { it is ContentNotAvailableException }?.let { e ->
        val reason = when (e) {
            is PrivateContentException -> "This video is private."
            is GeographicRestrictionException -> "This video is not available in your country."
            is PaidContentException -> "This video is only available to paying members."
            is YoutubeMusicPremiumContentException -> "This video needs YouTube Music Premium."
            is AccountTerminatedException -> "This channel's account was terminated."
            else -> e.message?.takeIf { it.isNotBlank() && it.length < 200 } ?: "This video is unavailable."
        }
        return AppError.Unavailable(reason)
    }
    chain.firstOrNull { it is ContentNotSupportedException }?.let {
        return AppError.Unavailable("This content type is not supported.")
    }
    chain.firstOrNull { it is UnknownHostException || it is ConnectException || it is InterruptedIOException || it is SocketException || it is SSLException }
        ?.let { return if (isOnline) AppError.Unknown("Network error: ${it.message}") else AppError.NoInternet }
    if (!isOnline && chain.any { it is IOException }) return AppError.NoInternet
    chain.firstOrNull { it is ExtractionException }?.let { return AppError.ExtractorBroken(it.message) }
    // Extractor bugs after a YouTube change often surface as NPEs or index errors.
    chain.firstOrNull {
        it is NullPointerException || it is IndexOutOfBoundsException || it is ClassCastException ||
            it is IllegalStateException && it.stackTrace.any { frame -> frame.className.startsWith("org.schabi.newpipe") }
    }?.let { return AppError.ExtractorBroken(it.toString()) }
    if (chain.any { it is IOException }) return AppError.Unknown("Network error: $message")
    return AppError.Unknown(message ?: javaClass.simpleName)
}
