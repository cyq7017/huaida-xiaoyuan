package cn.hygxy.campus

import android.webkit.CookieManager
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 淮安大学官方 i淮大 (portal.hau.edu.cn/portal-api) 原生客户端。
 * 用于拉取：校园卡余额与消费记录、真实当前校历周次、一卡通/晨跑直达链接。
 */
object PortalApiClient {
    private const val API_BASE = "https://portal.hau.edu.cn/portal-api"

    const val URL_SUPERAPP = "https://superapp.hau.edu.cn/"
    const val URL_CAS_SUPERAPP =
        "https://cas-new.hau.edu.cn/cas/login?service=https%3A%2F%2Fsuperapp.hau.edu.cn%2Fpages%2Ftab%2Findex%2Findex"
    const val URL_ECARD_HOME = "https://ecardnet.hau.edu.cn/server/auth/host/open?host=33&org=2"
    const val URL_MORNING_RUN = "https://msign.hau.edu.cn/caslogin.asp"

    data class EcardRecord(
        val time: String,
        val amount: String,
        val address: String
    )

    data class EcardSummary(
        val balance: String,
        val monthBalance: String,
        val records: List<EcardRecord>,
        val raw: JSONObject
    )

    private fun getJson(path: String, idToken: String): JSONObject {
        val conn = (URL("$API_BASE$path").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12000
            readTimeout = 15000
            setRequestProperty("X-Id-Token", idToken)
            setRequestProperty("X-Terminal-Info", "h5")
            setRequestProperty("Accept", "application/json")
        }
        val stream = if (conn.responseCode in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
        val text = BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
        return try {
            JSONObject(text)
        } catch (_: Exception) {
            JSONObject().put("_raw", text)
        }
    }

    fun fetchMyECard(idToken: String): EcardSummary {
        val resp = getJson("/v2/personalData/getMyECard", idToken)
        val data = resp.optJSONObject("data") ?: JSONObject()
        val bal = data.optString("balance", "")
        val monthBal = data.optString("monthBalance", "")
        val list = mutableListOf<EcardRecord>()
        val arr = data.optJSONArray("lastExpenditure")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                list.add(
                    EcardRecord(
                        time = o.optString("time", ""),
                        amount = o.optString("amount", ""),
                        address = o.optString("address", o.optString("payWay", ""))
                    )
                )
            }
        }
        val incArr = data.optJSONArray("lastIncome")
        if (incArr != null) {
            for (i in 0 until incArr.length()) {
                val o = incArr.optJSONObject(i) ?: continue
                val amt = o.optString("amount", "")
                val signedAmt = if (amt.isNotEmpty() && !amt.startsWith("+") && !amt.startsWith("-")) "+$amt" else amt
                list.add(
                    EcardRecord(
                        time = o.optString("time", ""),
                        amount = signedAmt,
                        address = o.optString("address", o.optString("payWay", "校园卡充值"))
                    )
                )
            }
        }
        list.sortByDescending { it.time }
        return EcardSummary(bal, monthBal, list, resp)
    }

    fun fetchCurrentTeachingWeek(idToken: String, todayDate: String): Int? {
        val resp = getJson("/v1/calendar/share/schedule/getWeekOfTeaching?today=$todayDate", idToken)
        val d1 = resp.optJSONObject("data")?.optJSONObject("data") ?: resp.optJSONObject("data") ?: return null
        val arr = d1.optJSONArray("date") ?: return null
        if (arr.length() == 0) return null
        return arr.optString(0).toIntOrNull()
    }

    data class EduExamResult(
        val needAuth: Boolean,
        val term: String,
        val formalText: String,
        val quizText: String,
        val debugNote: String = ""
    )

    data class MorningRunResult(
        val needAuth: Boolean,
        val runToday: String,
        val runReq: String,
        val needRun: String,
        val runHistSummary: String,
        val runRecordsText: String,
        val actToday: String,
        val actReq: String,
        val needAct: String,
        val actHistSummary: String,
        val actRecordsText: String,
        val debugNote: String = ""
    )

    /**
     * 共享 Android WebView CookieManager 发起 HTTP GET/POST，手动跟踪最多 8 次 302 重定向。
     */
    private fun httpWithWebCookies(
        urlStr: String,
        method: String = "GET",
        postBody: String? = null,
        referer: String? = null,
        memCookies: MutableMap<String, MutableMap<String, String>>? = null
    ): Pair<String, String> {
        val cm = CookieManager.getInstance()
        var currentUrl = urlStr
        var curMethod = method
        var curBody = postBody
        var curReferer = referer
        repeat(8) {
            val u = URL(currentUrl)
            val host = u.host.lowercase()
            val mergedMap = linkedMapOf<String, String>()
            val webCookie = cm.getCookie(currentUrl).orEmpty()
            webCookie.split(";").forEach { part ->
                val idx = part.indexOf('=')
                if (idx > 0) mergedMap[part.substring(0, idx).trim()] = part.substring(idx + 1).trim()
            }
            memCookies?.get(host)?.forEach { (k, v) -> mergedMap[k] = v }
            val cookieHdr = mergedMap.entries.joinToString("; ") { "${it.key}=${it.value}" }

            val conn = (u.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                requestMethod = curMethod
                connectTimeout = 12000
                readTimeout = 15000
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 Chrome/126.0.0.0 Mobile Safari/537.36")
                if (cookieHdr.isNotEmpty()) setRequestProperty("Cookie", cookieHdr)
                if (!curReferer.isNullOrEmpty()) setRequestProperty("Referer", curReferer)
                if (curMethod == "POST" && curBody != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                    outputStream.use { it.write(curBody!!.toByteArray(Charsets.UTF_8)) }
                }
            }
            val code = conn.responseCode
            val setCookies = conn.headerFields.entries
                .filter { it.key != null && it.key.equals("Set-Cookie", ignoreCase = true) }
                .flatMap { it.value }
            for (sc in setCookies) {
                cm.setCookie(currentUrl, sc)
                val first = sc.substringBefore(';').trim()
                val eq = first.indexOf('=')
                if (eq > 0 && memCookies != null) {
                    memCookies.getOrPut(host) { linkedMapOf() }[first.substring(0, eq).trim()] = first.substring(eq + 1).trim()
                }
            }
            if (code in 300..399) {
                val loc = conn.getHeaderField("Location").orEmpty()
                conn.disconnect()
                if (loc.isEmpty()) return currentUrl to ""
                curReferer = currentUrl
                currentUrl = URL(u, loc).toString()
                curMethod = "GET"
                curBody = null
            } else {
                val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
                val html = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                conn.disconnect()
                cm.flush()
                return currentUrl to html
            }
        }
        return currentUrl to ""
    }

    private fun stripHtmlTags(s: String): String {
        return s.replace(Regex("<script[^>]*>[\\s\\S]*?</script>", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("<style[^>]*>[\\s\\S]*?</style>", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("<[^>]+>"), " ")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun extractTableRowsText(html: String): List<String> {
        val out = mutableListOf<String>()
        val trRegex = Regex("<tr[^>]*>([\\s\\S]*?)</tr>", RegexOption.IGNORE_CASE)
        val tdRegex = Regex("<t[dh][^>]*>([\\s\\S]*?)</t[dh]>", RegexOption.IGNORE_CASE)
        for (m in trRegex.findAll(html)) {
            val cells = tdRegex.findAll(m.groupValues[1])
                .map { stripHtmlTags(it.groupValues[1]) }
                .filter { it.isNotEmpty() && it != "备注" }
                .toList()
            if (cells.size >= 3) {
                val row = cells.joinToString(" · ")
                if (!row.contains("课程名称") && !row.contains("未查询到") && !row.contains("没有查询到")) {
                    out.add(row)
                }
            }
        }
        return out
    }

    /**
     * 原生直连强智教务：拉取「正式考试安排」(/jsxsd/xsks/xsksap_list) 与「随堂考试查询」(/jsxsd/xsks/xsstk_list)。
     */
    fun fetchEduExamsNative(jwcBase: String = "https://vpn.hau.edu.cn/http/webvpn16c80c43017669b6434a4cf8bb21e7ba"): EduExamResult {
        val mem = mutableMapOf<String, MutableMap<String, String>>()
        // 先试探正式考试表单页
        var (u1, h1) = httpWithWebCookies("$jwcBase/jsxsd/xsks/xsksap_query", memCookies = mem)
        if (u1.contains("cas/login") || h1.contains("统一身份认证") || h1.contains("登录 - 淮安大学") || !h1.contains("xnxqid")) {
            // 若还未激活教务会话，尝试先访问 xsMain.jsp 建立 session
            val (um, hm) = httpWithWebCookies("$jwcBase/jsxsd/framework/xsMain.jsp", memCookies = mem)
            if (um.contains("cas/login") || hm.contains("统一身份认证") || (!hm.contains("教学一体化") && !hm.contains("xsks"))) {
                return EduExamResult(needAuth = true, term = "", formalText = "", quizText = "", debugNote = "needAuth url=$um")
            }
            val pair = httpWithWebCookies("$jwcBase/jsxsd/xsks/xsksap_query", referer = "$jwcBase/jsxsd/framework/xsMain.jsp", memCookies = mem)
            u1 = pair.first; h1 = pair.second
            if (!h1.contains("xnxqid")) {
                return EduExamResult(needAuth = true, term = "", formalText = "", quizText = "", debugNote = "no xnxqid url=$u1")
            }
        }

        val term = Regex("""<option[^>]*selected[^>]*value=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(h1)?.groupValues?.getOrNull(1)
            ?: Regex("""<option[^>]*value=["'](\d{4}-\d{4}-[12])["'][^>]*selected""", RegexOption.IGNORE_CASE).find(h1)?.groupValues?.getOrNull(1)
            ?: Regex("""<option[^>]*value=["'](\d{4}-\d{4}-[12])["']""").find(h1)?.groupValues?.getOrNull(1)
            ?: "2026-2027-1"

        val (_, fHtml) = httpWithWebCookies(
            "$jwcBase/jsxsd/xsks/xsksap_list",
            method = "POST",
            postBody = "xqlbmc=&xnxqid=${URLEncoder.encode(term, "UTF-8")}&xqlb=",
            referer = "$jwcBase/jsxsd/xsks/xsksap_query",
            memCookies = mem
        )
        val fRows = extractTableRowsText(fHtml)
        val formalText = if (fRows.isNotEmpty()) fRows.joinToString("\n") else "（本学期暂未公布正式考试）"

        // 随堂考试：先带 xsMain.jsp Referer 访问 /jsxsd/xsks/xsstk_query 再 POST /jsxsd/xsks/xsstk_list
        httpWithWebCookies("$jwcBase/jsxsd/xsks/xsstk_query", referer = "$jwcBase/jsxsd/framework/xsMain.jsp", memCookies = mem)
        val (_, qHtml) = httpWithWebCookies(
            "$jwcBase/jsxsd/xsks/xsstk_list",
            method = "POST",
            postBody = "xnxqid=${URLEncoder.encode(term, "UTF-8")}",
            referer = "$jwcBase/jsxsd/xsks/xsstk_query",
            memCookies = mem
        )
        val qRows = extractTableRowsText(qHtml)
        val quizText = if (qRows.isNotEmpty()) qRows.joinToString("\n") else "（本学期暂未公布随堂考试）"

        return EduExamResult(
            needAuth = false,
            term = term,
            formalText = formalText,
            quizText = quizText,
            debugNote = "term=$term formal=${fRows.size} quiz=${qRows.size}"
        )
    }

    /**
     * 原生直连阳光体育 (msign.hau.edu.cn/exercise)：
     * 自动解析 caslogin.asp 中的学号与卡号参数并绕过内网探测 iframe，同时抓回「晨跑」与「课外锻炼」全量数据。
     */
    fun fetchMorningRunNative(savedRunUrl: String = ""): MorningRunResult {
        val mem = mutableMapOf<String, MutableMap<String, String>>()
        val entryCandidates = listOfNotNull(
            savedRunUrl.takeIf { it.startsWith("https://") },
            "https://msign.hau.edu.cn/caslogin.asp"
        ).distinct()

        var baseExerciseUrl = ""
        var loginOk = false
        for (entry in entryCandidates) {
            val (u0, h0) = httpWithWebCookies(entry, memCookies = mem)
            if (u0.contains("cas/login") || h0.contains("统一身份认证") || h0.contains("城市热点")) continue
            if (h0.contains("晨跑") && (h0.contains("checking") || h0.contains("课外锻炼"))) {
                baseExerciseUrl = u0.substringBeforeLast("/")
                loginOk = true
                break
            }
            val tBase = Regex("""targetBase\s*=\s*["']([^"']+)["']""").find(h0)?.groupValues?.getOrNull(1)
            val cxx = Regex("""cxxgh\s*:\s*["']([^"']+)["']""").find(h0)?.groupValues?.getOrNull(1)
            val phy = Regex("""phycardhao\s*:\s*["']([^"']+)["']""").find(h0)?.groupValues?.getOrNull(1)
            if (!tBase.isNullOrEmpty() && !cxx.isNullOrEmpty() && !phy.isNullOrEmpty()) {
                val cloginUrl = "$tBase?cxxgh=${URLEncoder.encode(cxx, "UTF-8")}&phycardhao=${URLEncoder.encode(phy, "UTF-8")}"
                val (u1, h1) = httpWithWebCookies(cloginUrl, referer = u0, memCookies = mem)
                if (h1.contains("晨跑") && (h1.contains("checking") || h1.contains("课外锻炼"))) {
                    baseExerciseUrl = u1.substringBeforeLast("/")
                    loginOk = true
                    break
                }
            }
        }
        if (!loginOk || baseExerciseUrl.isEmpty()) {
            return MorningRunResult(true, "", "", "", "", "", "", "", "", "", "", "needAuth")
        }

        fun fetchSub(path: String): String {
            val (u, html) = httpWithWebCookies("$baseExerciseUrl/$path", referer = "$baseExerciseUrl/main", memCookies = mem)
            if (u.contains("cas/login") || html.contains("城市热点")) return ""
            return stripHtmlTags(html)
        }

        val rTodayRaw = fetchSub("checking")
        val rHistRaw = fetchSub("check_history")
        val rReqRaw = fetchSub("requirement")
        val aTodayRaw = fetchSub("kwchecking")
        val aHistRaw = fetchSub("kwcheck_history")
        val aReqRaw = fetchSub("kwrequirement")

        fun fmtToday(raw: String, emptyTip: String): String {
            if (raw.isBlank()) return emptyTip
            if (raw.contains("今天还没有签到") || raw.contains("暂未签到")) return "今日暂未签到"
            val ok = Regex("(成功|合格|已签到|未签到|失败|缺勤)").find(raw)?.groupValues?.getOrNull(1) ?: "已记录"
            val times = Regex("""\d{1,2}[:：]\d{2}(?::\d{2})?""").findAll(raw).map { it.value }.toList()
            val range = when {
                times.size >= 2 -> "${times.first()} ~ ${times.last()}"
                times.size == 1 -> times.first()
                else -> ""
            }
            val head = if (range.isNotEmpty()) "$ok · $range" else ok
            return "$head\n${raw.take(90)}"
        }

        fun fmtHistSum(raw: String): String {
            val ok = Regex("""(?:目前打卡成功|打卡成功|有效次数)[：:\s]*(\d+)""").find(raw)?.groupValues?.getOrNull(1)
            val left = Regex("""(?:距离打卡完成还有|距离完成还有|还差|剩余)[：:\s]*(\d+)""").find(raw)?.groupValues?.getOrNull(1)
            return when {
                ok != null && left != null -> "成功 ${ok} 次 · 还差 ${left} 次（点此查看历史明细）"
                ok != null -> "成功 ${ok} 次（点此查看历史明细）"
                else -> ""
            }
        }

        val needRun = when {
            Regex("不需要|免跑|无需").containsMatchIn(rReqRaw) -> "no"
            rReqRaw.contains("需要") || Regex("""距离打卡完成还有[：:\s]*\d+""").containsMatchIn(rHistRaw) -> "yes"
            else -> ""
        }
        val needAct = when {
            Regex("不需要|免参加|无需").containsMatchIn(aReqRaw) -> "no"
            aReqRaw.contains("需要") || Regex("""距离打卡完成还有[：:\s]*\d+""").containsMatchIn(aHistRaw) -> "yes"
            else -> ""
        }

        return MorningRunResult(
            needAuth = false,
            runToday = fmtToday(rTodayRaw, "今日暂未同步"),
            runReq = rReqRaw.ifEmpty { if (needRun == "yes") "本学期需要晨跑签到" else "已检测签到要求" },
            needRun = needRun,
            runHistSummary = fmtHistSum(rHistRaw),
            runRecordsText = rHistRaw.ifEmpty { rTodayRaw.ifEmpty { "暂无历史记录" } },
            actToday = fmtToday(aTodayRaw, "今日暂无课外锻炼记录"),
            actReq = aReqRaw.ifEmpty { if (needAct == "yes") "本学期需要参加课外锻炼" else "已检测考勤要求" },
            needAct = needAct,
            actHistSummary = fmtHistSum(aHistRaw),
            actRecordsText = aHistRaw.ifEmpty { aTodayRaw.ifEmpty { "暂无课外锻炼历史记录" } },
            debugNote = "rH=${rHistRaw.length} aH=${aHistRaw.length} rReq=${rReqRaw.take(24)} aReq=${aReqRaw.take(24)}"
        )
    }
}
