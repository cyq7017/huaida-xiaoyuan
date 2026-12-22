package cn.hygxy.campus

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.WebView
import android.widget.Toast

/**
 * 统一拦截支付 Scheme (微信 weixin://, 支付宝 alipays://, alipayqr://, intent:// 等)
 * 并处理 wx.tenpay.com Referer 校验与默认自动勾选微信支付。
 */
object PayWebHelper {

    private val PAY_SCHEMES = listOf("weixin://", "alipays://", "alipay://", "alipayqr://", "mqqapi://", "intent://", "upwrp://")

    fun handleUrlOverride(context: Context, view: WebView?, url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val lower = url.lowercase()

        if (PAY_SCHEMES.any { lower.startsWith(it) }) {
            return launchExternalPay(context, view, url)
        }

        // 支付宝收银台网页链接直接唤起支付宝或交由系统拦截
        if (lower.contains("mclient.alipay.com") || lower.contains("wappaygw.alipay.com") || lower.contains("alipay.com/cashier")) {
            if (lower.contains("scheme=") || lower.contains("startapp")) {
                return false
            }
        }

        // 微信 H5 支付 (wx.tenpay.com) 需要携带 pay.sinojy.cn 或当前 origin 作为 Referer
        if (lower.contains("wx.tenpay.com") && view != null) {
            val curHost = view.url.orEmpty()
            val referer = when {
                curHost.contains("ecardnet.hau.edu.cn") -> "https://ecardnet.hau.edu.cn/"
                curHost.contains("hau.edu.cn") -> "https://superapp.hau.edu.cn/"
                else -> "https://pay.sinojy.cn/"
            }
            view.loadUrl(url, mapOf("Referer" to referer))
            return true
        }

        if (!lower.startsWith("http://") && !lower.startsWith("https://") && !lower.startsWith("about:") && !lower.startsWith("blob:") && !lower.startsWith("data:")) {
            return launchExternalPay(context, view, url)
        }
        return false
    }

    /**
     * 在官方收银台页面加载完成后，自动默认选中「微信支付」。
     */
    fun injectDefaultWechatPay(view: WebView?, url: String?) {
        if (view == null || url.isNullOrBlank()) return
        if (!url.contains("pay.sinojy.cn") && !url.contains("sinojy.cn")) return
        val js = """
            (function(){
              if (window.__hygxyWxSelected) return;
              var els = Array.from(document.querySelectorAll('div,li,label,span,p,input'));
              for (var i = 0; i < els.length; i++) {
                var txt = (els[i].innerText || els[i].value || '').trim();
                if (txt.indexOf('微信支付') !== -1 && txt.length < 24) {
                  window.__hygxyWxSelected = true;
                  try { els[i].click(); } catch(e) {}
                  break;
                }
              }
            })();
        """.trimIndent()
        view.evaluateJavascript(js, null)
    }

    private fun launchExternalPay(context: Context, view: WebView?, url: String): Boolean {
        return try {
            val intent = if (url.startsWith("intent://", ignoreCase = true)) {
                Intent.parseUri(url, Intent.URI_INTENT_SCHEME).apply {
                    addCategory(Intent.CATEGORY_BROWSABLE)
                    component = null
                    selector = null
                }
            } else {
                Intent(Intent.ACTION_VIEW, Uri.parse(url))
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            if (url.startsWith("intent://", ignoreCase = true)) {
                try {
                    val parsed = Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
                    val fallback = parsed.getStringExtra("browser_fallback_url")
                    if (!fallback.isNullOrEmpty() && view != null) {
                        view.loadUrl(fallback)
                        return true
                    }
                } catch (_: Exception) {
                }
            }
            val tip = when {
                url.startsWith("weixin", ignoreCase = true) -> "未检测到微信客户端"
                url.startsWith("alipay", ignoreCase = true) -> "未检测到支付宝客户端"
                else -> "未检测到对应支付客户端"
            }
            Toast.makeText(context, tip, Toast.LENGTH_SHORT).show()
            true
        }
    }
}
