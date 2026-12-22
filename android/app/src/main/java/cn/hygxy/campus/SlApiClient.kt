package cn.hygxy.campus

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.random.Random

/**
 * 淮阴工学院掌上校园 (上联科技) 网关接口客户端。
 * 签名算法与请求头来自本地逆向结果：
 * token = md5("hgf434h767s3r56f" + md5(rand.takeLast(6) + md5(body)))
 * 关键鉴权：必须同时携带 sessionToken 请求头和 hygxy.mp.sinojy.cn 的 HttpOnly SESSION Cookie。
 */
object SlApiClient {
    const val BASE_URL = "https://hygxy.mp.sinojy.cn"
    const val DOMAIN = "hygxy.mp.sinojy.cn"
    private const val SALT = "hgf434h767s3r56f"
    private const val CHARS = "abcdefghijklmnopqrstuvwxyz0123456789"

    data class MenuItemOption(
        val title: String,
        val rechMerMapId: String,
        val rechTypeId: String = "",
        val rawJson: JSONObject = JSONObject()
    ) {
        override fun toString(): String = if (rechMerMapId.isNotEmpty()) "$title (ID:$rechMerMapId)" else title
    }

    private fun md5(input: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun randomStr(len: Int): String =
        (1..len).map { CHARS[Random.nextInt(CHARS.length)] }.joinToString("")

    fun post(path: String, data: JSONObject, sessionToken: String, cookie: String = ""): JSONObject {
        // Android org.json.JSONObject 会把 URL 中的 '/' 转义成 '\/'，导致后端验签不一致报 40310001
        val body = data.toString().replace("\\/", "/")
        val rand = randomStr(13)
        val token = md5(SALT + md5(rand.takeLast(6) + md5(body)))
        val tsTail = (System.currentTimeMillis() % 100000).toString().padStart(5, '0')
        val reqId = "403$tsTail${Random.nextInt(10000, 99999)}"

        val conn = (URL("$BASE_URL/api$path").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 20000
            doOutput = true
            setRequestProperty("Accept", "application/json, text/plain, */*")
            setRequestProperty("Content-Type", "application/json;charset=UTF-8")
            setRequestProperty("Origin", BASE_URL)
            setRequestProperty("Referer", "$BASE_URL/")
            setRequestProperty("requestSiteDomain", DOMAIN)
            setRequestProperty("requestid", reqId)
            setRequestProperty("rand", rand)
            setRequestProperty("token", token)
            if (sessionToken.isNotEmpty()) {
                setRequestProperty("sessionToken", sessionToken)
            }
            if (cookie.isNotEmpty()) {
                setRequestProperty("Cookie", cookie)
            }
        }

        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }

        val stream = if (conn.responseCode in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
        val text = BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
        return try {
            JSONObject(text)
        } catch (_: Exception) {
            JSONObject().apply {
                put("_raw", text)
                put("_status", conn.responseCode)
            }
        }
    }

    /**
     * 动态获取全校电费/缴费楼栋分类，并进一步拉取每个楼栋真实可用的 rechMerMapId。
     */
    fun fetchRechargeMenus(
        sessionToken: String,
        cookie: String = "",
        siteSystemId: Long = 108088,
        merchantId: String = "115263"
    ): Pair<List<MenuItemOption>, JSONObject> {
        val found = mutableListOf<MenuItemOption>()

        // 1. 真实缴费分类列表 (/rechargeMobileService/typeList)
        val typeResp = post("/rechargeMobileService/typeList", JSONObject().apply {
            put("merchantId", merchantId)
            put("domain", DOMAIN)
        }, sessionToken, cookie)

        // 解析 typeList 并对含电费或水电的分类调 merMapList 拿 rechMerMapId
        val typeNodes = mutableListOf<Pair<String, String>>() // id -> name
        collectTypeItems(typeResp, typeNodes)
        val priorityNodes = typeNodes.sortedByDescending { if (it.second.contains("电")) 1 else 0 }
        for ((typeId, typeName) in priorityNodes.take(12)) {
            val mapResp = post("/rechargeMobileService/merMapList", JSONObject().apply {
                put("merchantId", merchantId)
                put("rechTypeId", typeId)
            }, sessionToken, cookie)
            val before = found.size
            collectMerMapItems(mapResp, typeName, typeId, found)
            if (found.size == before) {
                collectMenus(mapResp, found)
            }
        }

        // 2. 兜底扫描页面配置和首页菜单
        if (found.isEmpty()) {
            val sl32Resp = post("/pageService/createPage", JSONObject().apply {
                put("domain", DOMAIN)
                put("condition", JSONArray())
                put("call_page_id", "SL320000")
                put("title_name", "")
            }, sessionToken, cookie)
            collectMenus(sl32Resp, found)

            val menuResp = post("/pageService/searchMenuList", JSONObject().apply {
                put("domain", DOMAIN)
                put("site_system_id", siteSystemId)
            }, sessionToken, cookie)
            collectMenus(menuResp, found)
        }

        val combined = JSONObject().apply {
            put("typeCount", typeNodes.size)
            put("typeList", typeResp)
        }
        return found.distinctBy { "${it.title}_${it.rechMerMapId}" } to combined
    }

    private fun collectTypeItems(node: Any?, out: MutableList<Pair<String, String>>) {
        when (node) {
            is JSONObject -> {
                val id = node.optString("id", "").ifEmpty { node.optString("rechTypeId", "") }
                val name = node.optString("rechTypeName", "").ifEmpty { node.optString("typeName", "") }
                if (id.isNotEmpty() && name.isNotEmpty()) {
                    out.add(id to name)
                }
                val keys = node.keys()
                while (keys.hasNext()) collectTypeItems(node.opt(keys.next()), out)
            }
            is JSONArray -> {
                for (i in 0 until node.length()) collectTypeItems(node.opt(i), out)
            }
        }
    }

    private fun collectMerMapItems(node: Any?, typeName: String, typeId: String, out: MutableList<MenuItemOption>) {
        when (node) {
            is JSONObject -> {
                val billObj = node.optJSONObject("rechBillMobile")
                if (billObj != null) {
                    val rid = billObj.optString("id", "")
                    val subName = billObj.optString("rechName", "").ifEmpty {
                        node.optString("rechName", "")
                    }
                    val display = if (subName.isNotEmpty() && !subName.equals(typeName, true)) {
                        "$typeName · $subName"
                    } else typeName
                    if (rid.isNotEmpty()) {
                        out.add(MenuItemOption(display, rid, typeId, node))
                    }
                }
                val keys = node.keys()
                while (keys.hasNext()) collectMerMapItems(node.opt(keys.next()), typeName, typeId, out)
            }
            is JSONArray -> {
                for (i in 0 until node.length()) collectMerMapItems(node.opt(i), typeName, typeId, out)
            }
        }
    }

    private fun collectMenus(node: Any?, out: MutableList<MenuItemOption>) {
        when (node) {
            is JSONObject -> {
                val rechId = node.optString("rechMerMapId", "")
                    .ifEmpty { node.optString("rech_mer_map_id", "") }
                    .ifEmpty { node.optString("dc_rechargetypeid", "") }
                if (rechId.isNotEmpty()) {
                    val title = node.optString("rechTypeName", "")
                        .ifEmpty { node.optString("site_type_name", "") }
                        .ifEmpty { node.optString("menuName", "") }
                        .ifEmpty { node.optString("menu_name", "") }
                        .ifEmpty { node.optString("name", "缴费项目") }
                    out.add(MenuItemOption(title, rechId, "", node))
                }
                val keys = node.keys()
                while (keys.hasNext()) collectMenus(node.opt(keys.next()), out)
            }
            is JSONArray -> {
                for (i in 0 until node.length()) collectMenus(node.opt(i), out)
            }
        }
    }

    data class ElectricityDetail(
        val remainPower: String,
        val remainBalance: String,
        val remainSubsidy: String,
        val buildingInfo: String,
        val deviceInfoJson: JSONObject?,
        val dataJson: JSONObject?,
        val rawResp: JSONObject
    )

    /**
     * 真机实测查电量核心接口：POST /api/rechargeMobileService/selectAndCheckOrder
     * 返回中剩余电量在 deviceInfo[0].unitValue，余额/补助在 infos 数组。
     */
    fun fetchRechargeDetail(
        sessionToken: String,
        cookie: String,
        merchantId: String,
        userInfoId: String,
        rechMerMapId: String,
        custRechNo: String
    ): ElectricityDetail {
        val req = JSONObject().apply {
            put("merchantId", merchantId.toIntOrNull() ?: merchantId)
            if (userInfoId.isNotEmpty()) {
                put("userInfoId", userInfoId.toLongOrNull() ?: userInfoId)
            }
            put("rechMerMapId", rechMerMapId.toIntOrNull() ?: rechMerMapId)
            put("custRechNo", custRechNo)
        }
        val resp = post("/rechargeMobileService/selectAndCheckOrder", req, sessionToken, cookie)
        var power = ""
        var balance = ""
        var subsidy = ""
        var bldg = ""
        var firstDev: JSONObject? = null
        val dataObj = resp.optJSONObject("datajson")
            ?: resp.optJSONObject("data_json")
            ?: resp.optJSONObject("data")
            ?: resp
        val devArr = dataObj.optJSONArray("deviceInfo")
        if (devArr != null && devArr.length() > 0) {
            firstDev = devArr.optJSONObject(0)
            if (firstDev != null) {
                val uVal = firstDev.optString("unitValue", "")
                val uTitle = firstDev.optString("unitTitle", "")
                if (uVal.isNotEmpty()) power = uVal
                bldg = firstDev.optString("nameValue", "")
                val infos = firstDev.optJSONArray("infos")
                if (infos != null) {
                    for (i in 0 until infos.length()) {
                        val item = infos.optJSONObject(i) ?: continue
                        val k = item.optString("keyName", "")
                        val v = item.optString("keyValue", "")
                        when {
                            k.contains("电量") && power.isEmpty() -> power = v
                            k.contains("余额") -> balance = v
                            k.contains("补助") -> subsidy = v
                        }
                    }
                }
                if (power.isEmpty() && uTitle.contains("电") && balance.isNotEmpty()) {
                    power = balance
                }
            }
        }
        return ElectricityDetail(power, balance, subsidy, bldg, firstDev, dataObj, resp)
    }

    fun checkRechargeOrder(
        sessionToken: String,
        cookie: String,
        merchantId: String,
        userInfoId: String,
        siteInfoId: String,
        rechMerMapId: String,
        accountNo: String,
        amount: String,
        receiveUrl: String,
        detailObj: ElectricityDetail? = null
    ): JSONObject {
        val rechObj = detailObj?.dataJson ?: JSONObject()
        val devObj = detailObj?.deviceInfoJson ?: JSONObject()
        val custNo = rechObj.optString("custRechNo", accountNo).ifEmpty { accountNo }
        val nameVal = devObj.optString("nameValue", custNo).ifEmpty { custNo }
        val payload = JSONObject().apply {
            put("merchantId", merchantId)
            put("userInfoId", userInfoId)
            put("rechMerMapId", rechMerMapId)
            put("siteInfoId", siteInfoId)
            put("siteName", "")
            put("keyValue", custNo)
            put("keyInfo", nameVal)
            put("summary1", "")
            put("summary2", "")
            put("totalAmount", amount)
            put("createdByUser", 1)
            put("createdByParty", 1)
            put("billFlag", rechObj.optString("billFlag", "0").ifEmpty { "0" })
            put("frequentContactsFlag", false)
            put("bills", JSONArray())
            put("receiveURL", receiveUrl)
            put("targetId", devObj.optString("targetId", ""))
            put("nameValue", nameVal)
            put("unitValue", devObj.optString("unitValue", ""))
            put("rechUnitName", rechObj.optString("rechUnitName", "淮安大学"))
            put("rechTypeName", rechObj.optString("rechTypeName", ""))
            put("summaryName1", rechObj.optString("summaryName1", ""))
            put("summaryName2", rechObj.optString("summaryName2", ""))
            put("pic", rechObj.optString("pictureUrl", ""))
            put("selfInputMax", rechObj.opt("selfInputMax") ?: 100.0)
            put("selfInputMin", rechObj.opt("selfInputMin") ?: 0.01)
            put("blacklistFlag", rechObj.optString("blacklistFlag", "0").ifEmpty { "0" })
            put("messageId", rechObj.opt("messageId") ?: JSONObject.NULL)
        }
        return post("/rechargeMobileService/toCheckPayRecharge", payload, sessionToken, cookie)
    }

    /**
     * 按 vender.js (0x384 / 0x398) 真实下单流程构建确认订单状态并调 toShowPayRecharge -> toPayRecharge
     */
    fun showPayRecharge(
        sessionToken: String,
        cookie: String,
        merchantId: String,
        userInfoId: String,
        siteInfoId: String,
        rechMerMapId: String,
        accountNo: String,
        amount: String,
        detailObj: ElectricityDetail?
    ): JSONObject {
        val rechObj = detailObj?.dataJson ?: JSONObject()
        val devObj = detailObj?.deviceInfoJson ?: JSONObject()
        val custNo = rechObj.optString("custRechNo", accountNo).ifEmpty { accountNo }
        val nameVal = devObj.optString("nameValue", custNo).ifEmpty { custNo }
        val stateObj = JSONObject().apply {
            put("merchantId", merchantId)
            put("userInfoId", userInfoId)
            put("rechMerMapId", rechMerMapId)
            put("siteInfoId", siteInfoId)
            put("siteName", "")
            put("keyValue", custNo)
            put("keyInfo", nameVal)
            put("summary1", "")
            put("summary2", "")
            put("totalAmount", amount)
            put("createdByUser", 1)
            put("createdByParty", 1)
            put("billFlag", rechObj.optString("billFlag", "0").ifEmpty { "0" })
            put("frequentContactsFlag", false)
            put("bills", JSONArray())
            put("type", 3)
            put("targetId", devObj.optString("targetId", ""))
            put("nameValue", nameVal)
            put("unitValue", devObj.optString("unitValue", ""))
            put("rechUnitName", rechObj.optString("rechUnitName", "淮安大学"))
            put("rechTypeName", rechObj.optString("rechTypeName", ""))
            put("summaryName1", rechObj.optString("summaryName1", ""))
            put("summaryName2", rechObj.optString("summaryName2", ""))
            put("pic", rechObj.optString("pictureUrl", ""))
            put("detail", JSONObject.NULL)
            put("merRechNo", JSONObject.NULL)
            put("expenses_item_id", rechObj.opt("expenses_item_id") ?: JSONObject.NULL)
            put("client_user_info_id", rechObj.opt("client_user_info_id") ?: JSONObject.NULL)
        }
        return post("/rechargeMobileService/toShowPayRecharge", JSONObject().put("list", stateObj), sessionToken, cookie)
    }

    fun createRechargeOrder(
        sessionToken: String,
        cookie: String,
        showPayResp: JSONObject,
        receiveUrl: String
    ): JSONObject {
        val listObj = showPayResp.optJSONObject("list")
            ?: showPayResp.optJSONObject("datajson")
            ?: showPayResp.optJSONObject("data")
            ?: JSONObject()
        val payload = JSONObject()
        val keys = listObj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            payload.put(k, listObj.opt(k))
        }
        payload.put("receiveURL", receiveUrl)
        if (!payload.has("tran_remark")) payload.put("tran_remark", "")
        payload.put("isOpen", "0")
        payload.put("invoiceHeaderType", "")
        payload.put("invoiceType", "")
        return post("/rechargeMobileService/toPayRecharge", payload, sessionToken, cookie)
    }

    /**
     * 从接口响应中提取支付跳转 URL 或表单 HTML（优先匹配 official codeUrl）。
     */
    fun extractPayTarget(resp: JSONObject): Pair<String?, String?> {
        val urlKeys = listOf("codeUrl", "payUrl", "pay_url", "redirectUrl", "url", "cashierUrl", "qrCodeUrl", "formUrl")
        val queue = ArrayDeque<JSONObject>()
        queue.add(resp)
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            for (k in urlKeys) {
                val v = cur.optString(k, "")
                if (v.startsWith("http://") || v.startsWith("https://")) {
                    return v to null
                }
            }
            val html = cur.optString("html", "").ifEmpty { cur.optString("payForm", "") }
            if (html.contains("<form", ignoreCase = true) || html.contains("<script", ignoreCase = true)) {
                return null to html
            }
            val keys = cur.keys()
            while (keys.hasNext()) {
                val child = cur.opt(keys.next())
                if (child is JSONObject) queue.add(child)
            }
        }
        return null to null
    }
}
