package eu.kanade.tachiyomi.network.interceptor

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.core.content.ContextCompat
import eu.kanade.tachiyomi.network.AndroidCookieJar
import eu.kanade.tachiyomi.util.system.isOutdated
import eu.kanade.tachiyomi.util.system.toast
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.MR
import tachiyomi.i18n.information_cloudflare_bypass_failure
import tachiyomi.i18n.information_webview_outdated
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

class CloudflareInterceptor(
    private val context: Context,
    private val cookieManager: AndroidCookieJar,
    defaultUserAgentProvider: () -> String,
) : WebViewInterceptor(context, defaultUserAgentProvider) {

    private val executor = ContextCompat.getMainExecutor(context)

    override fun shouldIntercept(response: Response): Boolean {
        // Check if Cloudflare anti-bot is on
        return response.code in ERROR_CODES && response.header("Server") in SERVER_CHECK
    }

    override fun intercept(chain: Interceptor.Chain, request: Request, response: Response): Response {
        try {
            response.close()
            cookieManager.remove(request.url, COOKIE_NAMES, 0)
            val oldCookie = cookieManager.get(request.url)
                .firstOrNull { it.name == "cf_clearance" }
            resolveWithWebView(request, oldCookie)

            return chain.proceed(request)
        }
        // Because OkHttp's enqueue only handles IOExceptions, wrap the exception so that
        // we don't crash the entire app
        catch (e: CloudflareBypassException) {
            throw IOException(context.stringResource(MR.strings.information_cloudflare_bypass_failure), e)
        } catch (e: Throwable) {
            throw IOException(e)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun resolveWithWebView(originalRequest: Request, oldCookie: Cookie?) {
        // Serialize WebView creation across concurrent extension requests so
        // opening Discover with multiple Cloudflare-protected sources never
        // spawns 6 Chromium WebViews on the Main thread simultaneously.
        if (!WEBVIEW_SEMAPHORE.tryAcquire(10, TimeUnit.SECONDS)) {
            throw CloudflareBypassException()
        }

        try {
            // We need to lock this thread until the WebView finds the challenge solution url, because
            // OkHttp doesn't support asynchronous interceptors.
            val latch = CountDownLatch(1)

            var webview: WebView? = null

            var challengeFound = false
            var cloudflareBypassed = false
            var isWebViewOutdated = false

            val origRequestUrl = originalRequest.url.toString()
            val headers = parseHeaders(originalRequest.headers)

            executor.execute {
                try {
                    webview = createWebView(originalRequest)

                    webview?.webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView, url: String) {
                            runCatching {
                                fun isCloudFlareBypassed(): Boolean {
                                    return cookieManager.get(origRequestUrl.toHttpUrl())
                                        .firstOrNull { it.name == "cf_clearance" }
                                        .let { it != null && it != oldCookie }
                                }

                                if (isCloudFlareBypassed()) {
                                    cloudflareBypassed = true
                                    latch.countDown()
                                }

                                if (url == origRequestUrl && !challengeFound) {
                                    // The first request didn't return the challenge, abort.
                                    latch.countDown()
                                }
                            }.onFailure {
                                latch.countDown()
                            }
                        }

                        override fun onReceivedError(
                            view: WebView,
                            request: WebResourceRequest,
                            error: WebResourceError,
                        ) {
                            runCatching {
                                if (request.isForMainFrame) {
                                    if (error.errorCode in ERROR_CODES) {
                                        // Found the Cloudflare challenge page.
                                        challengeFound = true
                                    } else {
                                        // Unlock thread, the challenge wasn't found.
                                        latch.countDown()
                                    }
                                }
                            }.onFailure {
                                latch.countDown()
                            }
                        }
                    }

                    webview?.loadUrl(origRequestUrl, headers)
                } catch (_: Throwable) {
                    // Never let a WebView initialization or load failure crash the Main thread.
                    latch.countDown()
                }
            }

            latch.awaitFor30Seconds()

            val cleanupLatch = CountDownLatch(1)
            executor.execute {
                try {
                    if (!cloudflareBypassed) {
                        isWebViewOutdated = webview?.isOutdated() == true
                    }

                    webview?.run {
                        stopLoading()
                        destroy()
                    }
                } catch (_: Throwable) {
                    // Ignore teardown errors on broken/MIUI WebView instances.
                } finally {
                    cleanupLatch.countDown()
                }
            }
            cleanupLatch.await(5, TimeUnit.SECONDS)

            // Throw exception if we failed to bypass Cloudflare
            if (!cloudflareBypassed) {
                // Prompt user to update WebView if it seems too outdated
                if (isWebViewOutdated) {
                    executor.execute {
                        runCatching {
                            context.toast(MR.strings.information_webview_outdated, Toast.LENGTH_LONG)
                        }
                    }
                }

                throw CloudflareBypassException()
            }
        } finally {
            WEBVIEW_SEMAPHORE.release()
        }
    }
}

private val WEBVIEW_SEMAPHORE = Semaphore(1)

private val ERROR_CODES = listOf(403, 503)
private val SERVER_CHECK = arrayOf("cloudflare-nginx", "cloudflare")
private val COOKIE_NAMES = listOf("cf_clearance")

private class CloudflareBypassException : Exception()
