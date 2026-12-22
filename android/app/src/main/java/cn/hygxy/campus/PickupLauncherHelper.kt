package cn.hygxy.campus

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.util.Log
import android.widget.Toast
import java.util.Locale

/**
 * 校园快递取件 Deep Link 与桌面快捷方式工具（纯本地跳转）。
 * 注：本模块设计借用自第三方独立快递取件工具（cn.pickup.launcher），
 * 因原作者信息遗失，如知情或原作者看到请联系 cyq13815638187@gmail.com。
 */
object PickupLauncherHelper {
    private const val TAG = "HygxyPickup"
    const val ACTION_OPEN = "cn.hygxy.campus.ACTION_PICKUP_OPEN"
    const val EXTRA_DESTINATION = "pickup_destination"

    enum class Destination(
        val key: String,
        val title: String,
        val subtitle: String,
        val pinLabel: String,
        val mark: String,
        val badgeBgHex: String,
        val accentHex: String,
        val packageName: String,
        val appUris: Array<String>,
        val webUri: String,
        val openAppWhenDeepLinkUnavailable: Boolean = false
    ) {
        CAINIAO(
            key = "cainiao",
            title = "菜鸟驿站取件",
            subtitle = "优先打开身份码，失败时进入菜鸟 App",
            pinLabel = "菜鸟码",
            mark = "菜",
            badgeBgHex = "#E7F4EB",
            accentHex = "#147848",
            packageName = "com.cainiao.wireless",
            appUris = arrayOf("cainiao://desktop/station_code"),
            webUri = "https://market.m.taobao.com/app/cn-yz/multi-activity/authCode.html?bizEntry=ALIPAY_GUOGUO",
            openAppWhenDeepLinkUnavailable = true
        ),
        TAOBAO(
            key = "taobao",
            title = "淘宝取件",
            subtitle = "打开淘宝菜鸟驿站中间的身份码",
            pinLabel = "淘宝码",
            mark = "淘",
            badgeBgHex = "#FFF0E3",
            accentHex = "#C24B12",
            packageName = "com.taobao.taobao",
            appUris = arrayOf(
                "taobao://m.taobao.com/tbopen/index.html?h5Url=https%3A%2F%2Fpages-fast.m.taobao.com%2Fwow%2Fz%2Funiapp%2F1011717%2Flast-mile-fe%2Fend-collect-platform%2Fidentity-code%3Fx-ssr%3Dtrue%26tab%3Dschool",
                "tbopen://m.taobao.com/tbopen/index.html?h5Url=https%3A%2F%2Fpages-fast.m.taobao.com%2Fwow%2Fz%2Funiapp%2F1011717%2Flast-mile-fe%2Fend-collect-platform%2Fidentity-code%3Fx-ssr%3Dtrue%26tab%3Dschool"
            ),
            webUri = "https://pages-fast.m.taobao.com/wow/z/uniapp/1011717/last-mile-fe/end-collect-platform/identity-code?x-ssr=true&tab=school"
        ),
        PINDUODUO(
            key = "pinduoduo",
            title = "拼多多取件",
            subtitle = "打开多多买菜取件身份码",
            pinLabel = "拼多多码",
            mark = "拼",
            badgeBgHex = "#FFE8EC",
            accentHex = "#BE233C",
            packageName = "com.xunmeng.pinduoduo",
            appUris = arrayOf(
                "pinduoduo://com.xunmeng.pinduoduo/mdkd/package?tab=ID_CODE&entry_source=11&refer_page_name=login&refer_page_sn=10169",
                "pinduoduo://com.xunmeng.pinduoduo/mdkd/package?tab=ID_CODE&entry_source=11",
                "pinduoduo://com.xunmeng.pinduoduo/mdkd/package"
            ),
            webUri = "https://m.pinduoduo.net/mdkd/package?entry_source=18&extra_params=from_wx_jump%3D1&p_channel=0"
        ),
        TAOBAO_PENDING(
            key = "taobao_pending",
            title = "淘宝待取快递",
            subtitle = "打开淘宝末端驿站待取列表",
            pinLabel = "淘宝待取",
            mark = "淘",
            badgeBgHex = "#FFF0E3",
            accentHex = "#C24B12",
            packageName = "com.taobao.taobao",
            appUris = arrayOf(
                "taobao://m.taobao.com/tbopen/index.html?h5Url=https%3A%2F%2Fpages-fast.m.taobao.com%2Fwow%2Fz%2Funiapp%2F1100333%2Flast-mile-fe%2Fm-end-school-tab%2Fhome",
                "tbopen://m.taobao.com/tbopen/index.html?h5Url=https%3A%2F%2Fpages-fast.m.taobao.com%2Fwow%2Fz%2Funiapp%2F1100333%2Flast-mile-fe%2Fm-end-school-tab%2Fhome"
            ),
            webUri = "https://pages-fast.m.taobao.com/wow/z/uniapp/1100333/last-mile-fe/m-end-school-tab/home"
        ),
        PINDUODUO_PENDING(
            key = "pinduoduo_pending",
            title = "拼多多待取快递",
            subtitle = "打开拼多多包裹待取列表",
            pinLabel = "拼多多待取",
            mark = "拼",
            badgeBgHex = "#FFE8EC",
            accentHex = "#BE233C",
            packageName = "com.xunmeng.pinduoduo",
            appUris = arrayOf("pinduoduo://com.xunmeng.pinduoduo/mdkd/package"),
            webUri = "https://m.pinduoduo.net/mdkd/package?entry_source=18&extra_params=from_wx_jump%3D1&p_channel=0"
        );

        companion object {
            fun fromKey(key: String?): Destination? {
                if (key.isNullOrBlank()) return null
                val lower = key.lowercase(Locale.ROOT)
                return entries.firstOrNull { it.key == lower }
            }
        }
    }

    fun fromIntent(intent: Intent?): Destination? {
        if (intent == null || intent.action != ACTION_OPEN) return null
        return Destination.fromKey(intent.getStringExtra(EXTRA_DESTINATION))
    }

    fun open(context: Context, destination: Destination) {
        for (uri in destination.appUris) {
            if (tryOpen(context, uri, destination.packageName)) return
        }
        if (destination.openAppWhenDeepLinkUnavailable && tryOpenInstalledApp(context, destination.packageName)) {
            Toast.makeText(
                context,
                "菜鸟身份码入口不可用，已打开菜鸟 App，请在首页进入身份码",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        if (tryOpen(context, destination.webUri, destination.packageName) || tryOpen(context, destination.webUri, null)) {
            return
        }
        Toast.makeText(context, "暂时无法打开${destination.title}", Toast.LENGTH_SHORT).show()
    }

    fun pinShortcut(context: Context, destination: Destination) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            Toast.makeText(context, "当前系统不支持固定快捷入口", Toast.LENGTH_SHORT).show()
            return
        }
        val shortcutManager = context.getSystemService(ShortcutManager::class.java)
        if (shortcutManager == null || !shortcutManager.isRequestPinShortcutSupported) {
            Toast.makeText(context, "当前桌面不支持固定快捷入口", Toast.LENGTH_SHORT).show()
            return
        }
        val launchIntent = Intent(context, MainActivity::class.java)
            .setAction(ACTION_OPEN)
            .putExtra(EXTRA_DESTINATION, destination.key)

        val iconRes = when (destination) {
            Destination.CAINIAO -> R.drawable.ic_shortcut_cainiao
            Destination.TAOBAO, Destination.TAOBAO_PENDING -> R.drawable.ic_shortcut_taobao
            Destination.PINDUODUO, Destination.PINDUODUO_PENDING -> R.drawable.ic_shortcut_pinduoduo
        }
        val shortcut = ShortcutInfo.Builder(context, "pickup_${destination.key}")
            .setShortLabel(destination.title)
            .setLongLabel("打开${destination.title}")
            .setIcon(Icon.createWithResource(context, iconRes))
            .setIntent(launchIntent)
            .build()

        shortcutManager.requestPinShortcut(shortcut, null)
    }

    private fun tryOpenInstalledApp(context: Context, packageName: String): Boolean {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (context !is android.app.Activity) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(launchIntent)
            true
        } catch (e: Exception) {
            Log.w(TAG, "Could not open app $packageName", e)
            false
        }
    }

    private fun tryOpen(context: Context, uri: String, packageName: String?): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri))
        if (packageName != null) {
            intent.setPackage(packageName)
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (context !is android.app.Activity) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            val resolved: ComponentName = intent.resolveActivity(context.getPackageManager()) ?: return false
            context.startActivity(intent)
            Log.i(TAG, "Opened $uri with ${resolved.flattenToShortString()}")
            true
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "ActivityNotFound for $uri", e)
            false
        } catch (e: Exception) {
            Log.w(TAG, "Could not open $uri", e)
            false
        }
    }
}
