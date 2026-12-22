package cn.hygxy.campus

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 本地多账号密码管理（记住密码、支持在设置页切换/登录他人账号）。
 * 所有数据仅保存在本机 SharedPreferences，绝不写死任何预设账号。
 */
object AccountManager {
    private const val PREF = "hygxy_accounts"
    private const val KEY_LIST = "account_list_json"
    private const val KEY_ACTIVE_ID = "active_account_id"

    data class SavedAccount(
        val id: String,
        val label: String,
        val portalUser: String,
        val portalPass: String,
        val campusUser: String,
        val campusPass: String
    ) {
        fun displayTitle(): String = label.ifBlank { portalUser.ifBlank { campusUser.ifBlank { "未命名账号" } } }
    }

    fun getAccounts(context: Context): MutableList<SavedAccount> {
        val raw = context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY_LIST, null)
            ?: return mutableListOf()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                SavedAccount(
                    id = o.optString("id"),
                    label = o.optString("label"),
                    portalUser = o.optString("portalUser"),
                    portalPass = o.optString("portalPass"),
                    campusUser = o.optString("campusUser"),
                    campusPass = o.optString("campusPass")
                )
            }.toMutableList()
        } catch (_: Exception) {
            mutableListOf()
        }
    }

    fun saveOrUpdateAccount(context: Context, acc: SavedAccount) {
        val list = getAccounts(context)
        val idx = list.indexOfFirst { it.id == acc.id }
        if (idx >= 0) list[idx] = acc else list.add(0, acc)
        val arr = JSONArray()
        list.forEach { a ->
            arr.put(JSONObject().apply {
                put("id", a.id)
                put("label", a.label)
                put("portalUser", a.portalUser)
                put("portalPass", a.portalPass)
                put("campusUser", a.campusUser)
                put("campusPass", a.campusPass)
            })
        }
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString(KEY_LIST, arr.toString())
            .putString(KEY_ACTIVE_ID, acc.id)
            .apply()
    }

    fun getActiveAccount(context: Context): SavedAccount? {
        val sp = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val activeId = sp.getString(KEY_ACTIVE_ID, null)
        val list = getAccounts(context)
        return list.firstOrNull { it.id == activeId } ?: list.firstOrNull()
    }

    fun setActiveAccount(context: Context, id: String) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString(KEY_ACTIVE_ID, id)
            .apply()
    }

    fun deleteAccount(context: Context, id: String) {
        val list = getAccounts(context).filter { it.id != id }
        val arr = JSONArray()
        list.forEach { a ->
            arr.put(JSONObject().apply {
                put("id", a.id)
                put("label", a.label)
                put("portalUser", a.portalUser)
                put("portalPass", a.portalPass)
                put("campusUser", a.campusUser)
                put("campusPass", a.campusPass)
            })
        }
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString(KEY_LIST, arr.toString())
            .apply()
    }
}
