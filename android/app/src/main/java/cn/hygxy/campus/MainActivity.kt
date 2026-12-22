package cn.hygxy.campus

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.os.CountDownTimer
import android.os.Environment
import android.os.Message
import android.provider.MediaStore
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.JsResult
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import cn.hygxy.campus.databinding.ActivityMainBinding
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    companion object {
        private const val PORTAL_URL =
            "https://vpn.hau.edu.cn/https/webvpn184ed6cb8c5ada297e39de32642789ccbc596452e8785e122cffe984a306244f"
        private const val PORTAL_LOGIN_URL =
            "https://vpn.hau.edu.cn/https/webvpnb2cd74743965c30ccb5d767e7305bb2197641b3418a9fd7d27cdb1cdedf129ff/cas/login?service=https%3A%2F%2Fvpn.hau.edu.cn%2Fenlink%2Fapi%2Fclient%2Fcallback%2Fcas"
        private const val CAMPUS_URL = "https://hygxy.mp.sinojy.cn/"
        private const val EDU_MAIN_URL =
            "https://vpn.hau.edu.cn/http/webvpn16c80c43017669b6434a4cf8bb21e7ba/jsxsd/framework/xsMain.jsp"
        private const val MORNING_RUN_URL = "https://msign.hau.edu.cn/caslogin.asp"
        private const val GITHUB_REPO_URL = "https://github.com/cyq7017/huaida-xiaoyuan"
        private const val PREF_NAME = "hygxy_session"
    }

    private lateinit var binding: ActivityMainBinding
    private var currentTab = R.id.nav_today
    private var browserShowCampus = false
    private var currentWeek = 15
    private var wizardStep = 0 // 0=关闭, 1=官网登录, 2=电费充值登录
    private var campusSubPage = 0 // 0=一级四气泡, 1=电费, 2=一卡通, 3=阳光晨跑·课外活动, 4=教务中心, 5=快递取件
    private var pendingPortalClickText: String? = null
    private var pendingEcardSubText: String? = null
    private var pendingEcardRechargeAmt: String? = null
    private var morningRunAutoSync = false
    private var eduDataAutoSync = false
    private var headlessCampusActive = false
    private var headlessPortalActive = false
    private var lastPortalLoadWasHeadless = false
    private var lastPortalTokenSyncMs = 0L
    private var lastEcardApiSyncMs = 0L
    private var eduExamFormalCache = ""
    private var eduExamQuizCache = ""
    private val elecAutoRunnable = Runnable { advanceElecAutomation() }
    private var selectedElecCampus: String = "meicheng" // beijing | meicheng | xiaohu
    private var elecAutoActive = false
    private var elecAutoPay = false
    private var elecAutoStepDeadlineMs = 0L
    private var elecAutoAmount = "50"
    private var elecAutoTargetKeywords: List<String> = emptyList()
    private var elecAutoTargetMerId: String = "388"
    private var elecAutoFullRoom = ""
    private var lastAutoScheduleSyncMs = 0L
    private var lastCasAutoSubmitMs = 0L
    private var lastDeviceInfo: JSONObject? = null
    private var campusLoginVerifying = false
    private var campusLoginVerifyElecAfter = false
    private var campusNeedResetBeforeVerify = false
    private var campusLoginDeadlineMs = 0L
    private var campusLoginErrorShown = false
    private val campusLoginVerifyRunnable = Runnable { advanceCampusLoginVerify() }
    private var portalLoginVerifying = false
    private var portalLoginSubmitted = false
    private var portalLoginErrorShown = false
    private val portalLoginTimeoutRunnable = Runnable {
        if (portalLoginVerifying) {
            portalLoginVerifying = false
            portalLoginSubmitted = false
            releaseHeadlessWeb(isCampus = false)
            Toast.makeText(this, "官网登录验证超时，请核对学号密码后重试", Toast.LENGTH_LONG).show()
        }
    }
    private var headlessScheduleSync = false
    private val scheduleSyncTimeoutRunnable = Runnable {
        if (headlessScheduleSync) {
            val wasSilent = headlessScheduleSyncSilent
            headlessScheduleSync = false
            headlessScheduleSyncSilent = false
            releaseHeadlessWeb(isCampus = false)
            if (!wasSilent) {
                Toast.makeText(this, "后台同步课表超时，请确认官网账号已登录", Toast.LENGTH_LONG).show()
            }
        }
    }
    private var headlessEcardSync = false
    private val ecardSyncTimeoutRunnable = Runnable {
        if (headlessEcardSync) {
            headlessEcardSync = false
            releaseHeadlessWeb(isCampus = false)
            Toast.makeText(this, "后台同步校园卡超时，请确认官网账号已登录", Toast.LENGTH_SHORT).show()
        }
    }
    private var morningRunAuthRetried = false
    private var elecPayLoadingDialog: AlertDialog? = null
    private val elecPayTimeoutRunnable = Runnable { onElecPayLoadTimeout() }
    private var schedSwipeDownX = 0f
    private var schedSwipeDownY = 0f
    private var schedSwiped = false
    private var privacyCountdownTimer: CountDownTimer? = null
    private var preserveCampusSubPageOnce = false
    private var skipPortalNavRefreshOnce = false
    private var pendingScheduleAfterEdu = false
    private var headlessScheduleSyncSilent = false
    private val eduSyncTimeoutRunnable = Runnable {
        if (eduDataAutoSync) {
            eduDataAutoSync = false
            releaseHeadlessWeb(isCampus = false)
            maybeRunPendingScheduleAfterEdu()
        }
    }
    private val prefs by lazy { getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE) }

    private val pickScheduleImageLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            importScheduleFromImageUri(uri)
        }
    }

    private val notifyPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            binding.tvRemindStatus.text = CourseAlarmHelper.scheduleNextReminder(this)
        } else {
            Toast.makeText(this, "未授予通知权限，无法弹出上课提醒", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val nightMode = prefs.getInt("nightMode", AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        AppCompatDelegate.setDefaultNightMode(nightMode)
        super.onCreate(savedInstanceState)

        PickupLauncherHelper.fromIntent(intent)?.let { dest ->
            PickupLauncherHelper.open(this, dest)
            finish()
            return
        }

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        currentWeek = ScheduleManager.getCurrentRealWeek(this)
        binding.tvWeekTitle.text = "第 $currentWeek 周"
        if (prefs.getString("sessionToken", "") == "null") {
            prefs.edit().remove("sessionToken").apply()
        }
        val oldEdu = prefs.getString("url_edu_home", "").orEmpty()
        if (oldEdu.contains("jwc.hyit.edu.cn")) {
            prefs.edit().remove("url_edu_home").apply()
        }
        if (prefs.getString("url_edu_exam", "").orEmpty().contains("/info/")) {
            prefs.edit().remove("url_edu_exam").apply()
        }
        if (prefs.getString("run_today_status", "").orEmpty().contains("全部主管部门")
            || prefs.getString("run_records_text", "").orEmpty().contains("全部主管部门")
            || prefs.getString("run_req_text", "").orEmpty().contains("历史签到")
        ) {
            prefs.edit().remove("run_today_status").remove("run_records_text").remove("run_req_text")
                .remove("run_history_summary").remove("act_history_summary").remove("sync_date_morning_run").apply()
        }
        selectedElecCampus = prefs.getString("saved_elec_campus", "meicheng").orEmpty().ifEmpty { "meicheng" }
        binding.etBuildingNo.setText(prefs.getString("saved_buildingNo", ""))
        val savedRoomRaw = prefs.getString("saved_accountNo", "").orEmpty()
        binding.etAccountNo.setText(savedRoomRaw)
        listOf("url_edu_home", "url_edu_schedule", "url_edu_select", "url_edu_exam", "url_morning_run", "url_ecard_home", "url_ecard_recharge", "url_ecard_records", "url_ecard_loss", "url_ecard_lost_query").forEach { k ->
            val v = prefs.getString(k, "").orEmpty()
            val badVpn = !v.startsWith("https://vpn.hau.edu.cn/https/") &&
                !v.startsWith("https://vpn.hau.edu.cn/http/") &&
                !v.startsWith("https://vpn.hau.edu.cn/enlink/")
            if (v.isNotEmpty() && (badVpn || v.contains("/info/"))) {
                prefs.edit().remove(k).apply()
            }
        }

        CookieManager.getInstance().setAcceptCookie(true)
        binding.webPortal.addJavascriptInterface(EduBridge(), "HygxyEduBridge")
        binding.webCampus.addJavascriptInterface(CampusBridge(), "HygxyCampusBridge")
        setupWebView(binding.webPortal, isCampus = false)
        setupWebView(binding.webCampus, isCampus = true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(binding.webPortal, true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(binding.webCampus, true)
        // 启动时不自动加载双巨型网页，避免后台 GC Alloc 卡顿；按需或每日首次再加载
        binding.webPortal.onPause()
        binding.webCampus.onPause()

        setupGreetingHeader()
        setupNavigation()
        setupTodayAndSchedule()
        setupCampusActions()
        setupThemeSettings()
        setupAboutSettings()
        setupAccountSettings()
        setupReminderSettings()
        setupWizardActions()
        refreshMorningRunUiFromPrefs()
        refreshEduCenterUiFromPrefs()

        val palette = AppThemePalette.fromId(prefs.getString("themeId", AppThemePalette.SKY_BLUE.id))
        applyThemePalette(palette)
        refreshSessionStatusUi()
        refreshEcardUiFromPrefs()
        renderTodayTab()
        renderScheduleGrid()

        // 首次使用先展示安全说明与使用责任书（5秒倒计时后可点「我已同意」），同意后再进入登录或每日/每周同步
        binding.bottomNav.selectedItemId = R.id.nav_today
        if (!prefs.getBoolean("privacy_accepted", false)) {
            binding.root.post { showPrivacyDisclaimerDialog() }
        } else {
            proceedAfterPrivacyAccepted()
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (currentTab == R.id.nav_portal) {
                    val activeWv = if (browserShowCampus) binding.webCampus else binding.webPortal
                    if (activeWv.canGoBack()) {
                        activeWv.goBack()
                        return
                    }
                }
                if (currentTab == R.id.nav_campus && campusSubPage != 0) {
                    showCampusSubPage(0)
                    return
                }
                if (currentTab != R.id.nav_today) {
                    binding.bottomNav.selectedItemId = R.id.nav_today
                } else {
                    finish()
                }
            }
        })
    }

    override fun onDestroy() {
        privacyCountdownTimer?.cancel()
        privacyCountdownTimer = null
        binding.webPortal.removeCallbacks(eduSyncTimeoutRunnable)
        super.onDestroy()
    }

    private fun proceedAfterPrivacyAccepted() {
        val alreadyLogged = prefs.getBoolean("wizard_done", false) ||
            prefs.getString("sessionToken", "").orEmpty().isNotEmpty() ||
            prefs.getBoolean("portal_logged", false)
        if (!alreadyLogged) {
            binding.root.post { startLoginWizard() }
        } else {
            if (!isSyncedToday("ecard") && prefs.getString("superapp_idToken", "").orEmpty().isNotEmpty()) {
                refreshEcardDataAsync(silent = true)
            }
            maybeRunAutoDailyWeeklySyncIfNeeded()
        }
    }

    private fun maybeRunAutoDailyWeeklySyncIfNeeded() {
        if (!prefs.getBoolean("privacy_accepted", false)) return
        val acc = AccountManager.getActiveAccount(this)
        val hasPortalReady = prefs.getBoolean("portal_logged", false) ||
            (!acc?.portalUser.isNullOrBlank() && !acc?.portalPass.isNullOrBlank())
        if (!hasPortalReady) return

        val needExamToday = !isSyncedToday("edu") || prefs.getString("edu_exams_text", "").orEmpty().isBlank()
        val needScheduleWeek = !isSyncedThisWeek("schedule") || ScheduleManager.getCourses(this).isEmpty()

        when {
            needExamToday && needScheduleWeek -> {
                pendingScheduleAfterEdu = true
                syncEduCenterHeadless(targetKind = "考试安排", force = false, silent = true)
            }
            needExamToday -> syncEduCenterHeadless(targetKind = "考试安排", force = false, silent = true)
            needScheduleWeek -> syncScheduleHeadless(force = false, silent = true)
        }
    }

    private fun showPrivacyDisclaimerDialog(readOnly: Boolean = false) {
        privacyCountdownTimer?.cancel()
        val density = resources.displayMetrics.density
        val primary = AppThemePalette.fromId(prefs.getString("themeId", AppThemePalette.SKY_BLUE.id)).primaryColor

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * density).toInt(), (20 * density).toInt(), (20 * density).toInt(), (16 * density).toInt())
            background = GradientDrawable().apply {
                setColor(ContextCompat.getColor(this@MainActivity, R.color.card_bg))
                setStroke((1 * density).toInt(), ContextCompat.getColor(this@MainActivity, R.color.card_stroke))
                cornerRadius = 22f * density
            }
        }
        card.addView(TextView(this).apply {
            text = "安全说明与使用责任书"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_main))
            setPadding(0, 0, 0, (10 * density).toInt())
        })

        val bodyTv = TextView(this).apply {
            text = """
                欢迎使用「淮大校园」！使用前请仔细阅读以下安全说明与使用责任条款：

                1. 隐私与账号安全保障
                本软件绝不会向任何开发者服务器或第三方平台上传、采集或共享您的学号、密码、Cookie、登录令牌、课程表、一卡通余额或宿舍电费信息。所有账号凭证与缓存数据均仅保存在您本机本地存储中，网络请求仅直连淮安大学官方门户、教务系统及官方电费充值平台。

                2. 智能同步机制说明
                为减轻校方服务器负担并保障响应速度，课程表默认每周自动刷新一次（您随时可在课表页或教务页手动强制刷新）；考试通知默认每日自动刷新一次。

                3. 用户使用责任书
                • 本软件仅提供校园信息便捷查询、课表通知辅助及官网快捷跳转服务，不代表学校官方发布渠道；各项业务数据与支付结果均以学校官网及官方收银台为准。
                • 在线缴纳电费前，请务必仔细核对校区、楼栋、宿舍号及充值金额。因个人操作失误、填错寝室号、网络异常或官方系统维护造成的损失，由使用者自行承担责任。
                • 请妥善保管个人校园账号密码，遵守国家法律法规及学校信息化管理规定，不得将本工具用于任何恶意并发请求或违规用途。

                4. 功能致谢与声明
                「快递取件」模块参考了网络开源分享方案（暂未联系上原作者；如有权益人看到，请联系 cyq13815638187@gmail.com 沟通或补充署名）。
            """.trimIndent()
            textSize = 13.5f
            setLineSpacing(5f, 1.22f)
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_sub))
        }
        val sv = android.widget.ScrollView(this).apply {
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            isVerticalScrollBarEnabled = true
            addView(bodyTv)
        }
        val maxBodyH = (resources.displayMetrics.heightPixels * 0.46f).toInt()
        card.addView(sv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, maxBodyH))

        val dlg = AlertDialog.Builder(this).setView(card).create()
        dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dlg.setCancelable(readOnly)
        dlg.setCanceledOnTouchOutside(readOnly)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, (16 * density).toInt(), 0, 0)
        }
        val disabledBg = GradientDrawable().apply {
            setColor(ColorUtils.setAlphaComponent(primary, 96))
            cornerRadius = 14f * density
        }
        val enabledBg = GradientDrawable().apply {
            setColor(primary)
            cornerRadius = 14f * density
        }
        if (!readOnly) {
            val btnExit = TextView(this).apply {
                text = "不同意并退出"
                textSize = 13f
                gravity = Gravity.CENTER
                background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_pill)
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_sub))
                setPadding((16 * density).toInt(), (10 * density).toInt(), (16 * density).toInt(), (10 * density).toInt())
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = (10 * density).toInt()
                }
                setOnClickListener {
                    privacyCountdownTimer?.cancel()
                    dlg.dismiss()
                    finishAffinity()
                }
            }
            btnRow.addView(btnExit)
        }
        val btnAgree = TextView(this).apply {
            text = if (readOnly) "我知道了" else "我已同意 (5s)"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = if (readOnly) enabledBg else disabledBg
            isEnabled = readOnly
            isClickable = readOnly
            setPadding((20 * density).toInt(), (10 * density).toInt(), (20 * density).toInt(), (10 * density).toInt())
        }
        btnRow.addView(btnAgree)
        card.addView(btnRow)

        if (!readOnly) {
            privacyCountdownTimer = object : CountDownTimer(5000L, 1000L) {
                override fun onTick(millisUntilFinished: Long) {
                    val sec = ((millisUntilFinished + 999L) / 1000L).toInt().coerceAtLeast(1)
                    btnAgree.text = "我已同意 (${sec}s)"
                }

                override fun onFinish() {
                    btnAgree.text = "我已同意"
                    btnAgree.isEnabled = true
                    btnAgree.isClickable = true
                    btnAgree.background = enabledBg
                }
            }.start()
        }

        btnAgree.setOnClickListener {
            if (!btnAgree.isEnabled) return@setOnClickListener
            privacyCountdownTimer?.cancel()
            if (!readOnly) {
                prefs.edit().putBoolean("privacy_accepted", true).apply()
            }
            dlg.dismiss()
            if (!readOnly) {
                proceedAfterPrivacyAccepted()
            }
        }
        dlg.setOnDismissListener {
            privacyCountdownTimer?.cancel()
            privacyCountdownTimer = null
        }
        dlg.show()
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        PickupLauncherHelper.fromIntent(intent)?.let { dest ->
            PickupLauncherHelper.open(this, dest)
        }
    }

    private fun setupGreetingHeader() {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        binding.tvGreeting.text = when {
            hour < 6 -> "夜深了!"
            hour < 11 -> "上午好!"
            hour < 14 -> "中午好!"
            hour < 18 -> "下午好!"
            else -> "晚上好!"
        }
        val dateStr = SimpleDateFormat("M月d日 EEEE", Locale.CHINA).format(Date())
        binding.tvDateSub.text = "$dateStr · 第${currentWeek}周 · 淮安大学"
    }

    private fun setupNavigation() {
        binding.bottomNav.setOnItemSelectedListener { itemId ->
            switchTab(itemId)
        }
        binding.btnWebBack.setOnClickListener {
            val activeWv = if (browserShowCampus) binding.webCampus else binding.webPortal
            if (activeWv.canGoBack()) activeWv.goBack()
        }
        binding.btnWebRefresh.setOnClickListener {
            val activeWv = if (browserShowCampus) binding.webCampus else binding.webPortal
            activeWv.reload()
        }
        binding.btnWebSwitchEngine.setOnClickListener {
            showBrowserTab(campusMode = !browserShowCampus, targetUrl = null, title = null)
        }
        binding.btnWebGrabSchedule.setOnClickListener {
            grabScheduleFromEduWeb(manual = true)
        }
    }

    private fun switchTab(tabId: Int) {
        currentTab = tabId
        binding.layoutToday.visibility = if (tabId == R.id.nav_today) View.VISIBLE else View.GONE
        binding.layoutSchedule.visibility = if (tabId == R.id.nav_schedule) View.VISIBLE else View.GONE
        binding.layoutCampusHub.visibility = if (tabId == R.id.nav_campus) View.VISIBLE else View.GONE
        binding.layoutSettings.visibility = if (tabId == R.id.nav_settings) View.VISIBLE else View.GONE

        if (tabId == R.id.nav_portal) {
            headlessCampusActive = false
            headlessPortalActive = false
            binding.layoutBrowser.visibility = View.VISIBLE
            binding.layoutBrowser.alpha = 1f
            binding.layoutBrowser.bringToFront()
            val fromNavClick = !skipPortalNavRefreshOnce
            skipPortalNavRefreshOnce = false
            if (fromNavClick) {
                clearBackgroundPortalAutomationForManualBrowse()
                browserShowCampus = false
                binding.webPortal.visibility = View.VISIBLE
                binding.webCampus.visibility = View.GONE
                binding.webPortal.onResume()
                binding.webCampus.onPause()
                binding.btnWebSwitchEngine.text = "切到电费"
                binding.btnWebGrabSchedule.visibility = View.VISIBLE
                loadPortalStudentHome(forceLoad = true)
            } else {
                if (browserShowCampus) {
                    binding.webCampus.onResume()
                    binding.webPortal.onPause()
                } else {
                    binding.webPortal.onResume()
                    binding.webCampus.onPause()
                }
                ensureBrowserLoaded(browserShowCampus)
            }
        } else {
            if (!headlessCampusActive && !headlessPortalActive) {
                binding.layoutBrowser.visibility = View.GONE
                binding.webPortal.onPause()
                binding.webCampus.onPause()
            }
            when (tabId) {
                R.id.nav_today -> binding.layoutToday.bringToFront()
                R.id.nav_schedule -> binding.layoutSchedule.bringToFront()
                R.id.nav_campus -> binding.layoutCampusHub.bringToFront()
                R.id.nav_settings -> binding.layoutSettings.bringToFront()
            }
        }

        val isWeb = tabId == R.id.nav_portal
        binding.webHeaderBar.visibility = if (isWeb) View.VISIBLE else View.GONE
        if (!isWeb) binding.progressBar.visibility = View.GONE

        if (tabId == R.id.nav_campus || tabId == R.id.nav_today) {
            refreshSessionStatusUi()
            if (tabId == R.id.nav_campus) {
                val targetSub = if (preserveCampusSubPageOnce) {
                    preserveCampusSubPageOnce = false
                    campusSubPage
                } else {
                    0
                }
                showCampusSubPage(targetSub)
            }
        }
    }

    private fun showCampusSubPage(page: Int) {
        campusSubPage = page
        binding.layoutCampusLevel1.visibility = if (page == 0) View.VISIBLE else View.GONE
        binding.layoutCampusElecDetail.visibility = if (page == 1) View.VISIBLE else View.GONE
        binding.layoutCampusEcardDetail.visibility = if (page == 2) View.VISIBLE else View.GONE
        binding.layoutCampusRunDetail.visibility = if (page == 3) View.VISIBLE else View.GONE
        binding.layoutCampusEduDetail.visibility = if (page == 4) View.VISIBLE else View.GONE
        binding.layoutCampusPickupDetail.visibility = if (page == 5) View.VISIBLE else View.GONE
        if (page == 4) refreshEduCenterUiFromPrefs()
    }

    private fun showBrowserTab(campusMode: Boolean, targetUrl: String?, title: String?) {
        headlessCampusActive = false
        headlessPortalActive = false
        browserShowCampus = campusMode
        binding.webPortal.visibility = if (campusMode) View.GONE else View.VISIBLE
        binding.webCampus.visibility = if (campusMode) View.VISIBLE else View.GONE
        if (campusMode) {
            binding.webCampus.onResume()
            binding.webPortal.onPause()
        } else {
            binding.webPortal.onResume()
            binding.webCampus.onPause()
        }
        binding.btnWebSwitchEngine.text = if (campusMode) "切到官网" else "切到电费"
        binding.btnWebGrabSchedule.visibility = if (campusMode) View.GONE else View.VISIBLE
        binding.tvWebTitle.text = title ?: if (campusMode) "电费充值" else "淮安大学 · 官网"
        if (!targetUrl.isNullOrBlank()) {
            if (campusMode) {
                binding.webCampus.loadUrl(targetUrl)
            } else {
                lastPortalLoadWasHeadless = false
                binding.webPortal.loadUrl(targetUrl)
            }
        } else {
            ensureBrowserLoaded(campusMode)
        }
        skipPortalNavRefreshOnce = true
        if (binding.bottomNav.selectedItemId != R.id.nav_portal) {
            binding.bottomNav.selectedItemId = R.id.nav_portal
        } else {
            switchTab(R.id.nav_portal)
        }
    }

    private fun clearBackgroundPortalAutomationForManualBrowse() {
        pendingPortalClickText = null
        pendingEcardSubText = null
        eduDataAutoSync = false
        headlessScheduleSync = false
        headlessScheduleSyncSilent = false
        headlessEcardSync = false
        morningRunAutoSync = false
        pendingScheduleAfterEdu = false
        binding.webPortal.removeCallbacks(eduSyncTimeoutRunnable)
        binding.webPortal.removeCallbacks(scheduleSyncTimeoutRunnable)
        binding.webPortal.removeCallbacks(ecardSyncTimeoutRunnable)
    }

    private fun loadPortalStudentHome(forceLoad: Boolean) {
        lastPortalLoadWasHeadless = false
        binding.tvWebTitle.text = "淮安大学 · 官网"
        val u = binding.webPortal.url.orEmpty()
        if (forceLoad || u.isBlank() || u == "about:blank") {
            binding.webPortal.loadUrl(PORTAL_URL)
        }
    }

    private fun ensureBrowserLoaded(campusMode: Boolean) {
        if (campusMode) {
            val u = binding.webCampus.url.orEmpty()
            if (u.isBlank() || u == "about:blank") {
                binding.tvWebTitle.text = "电费充值"
                binding.webCampus.loadUrl(CAMPUS_URL)
            }
        } else {
            val u = binding.webPortal.url.orEmpty()
            if (u.isBlank() || u == "about:blank" || lastPortalLoadWasHeadless) {
                loadPortalStudentHome(forceLoad = true)
            }
        }
    }

    // ==================== 原生双端登录向导与后台密码校验 ====================

    private fun startLoginWizard(focusCampus: Boolean = false, afterCampusElec: Boolean = false) {
        wizardStep = 0
        binding.cardWizardBanner.visibility = View.GONE
        showNativeLoginDialog(
            title = if (focusCampus) "电费充值登录" else "淮安大学 · 账号登录",
            focusCampus = focusCampus,
            afterCampusSuccessStartElec = afterCampusElec
        )
    }

    private fun updateWizardUi() {
        binding.cardWizardBanner.visibility = View.GONE
    }

    private fun setupWizardActions() {
        binding.btnTodayLoginWizard.setOnClickListener { startLoginWizard() }
        binding.btnRestartWizard.setOnClickListener { startLoginWizard() }
        binding.btnWizardSkip.setOnClickListener {
            wizardStep = 0
            prefs.edit().putBoolean("wizard_done", true).apply()
            binding.cardWizardBanner.visibility = View.GONE
        }
        binding.btnWizardNext.setOnClickListener {
            binding.cardWizardBanner.visibility = View.GONE
            startLoginWizard()
        }
    }

    private fun showNativeLoginDialog(
        title: String = "淮安大学 · 账号登录",
        focusCampus: Boolean = false,
        afterCampusSuccessStartElec: Boolean = false
    ) {
        val density = resources.displayMetrics.density
        val acc = AccountManager.getActiveAccount(this)
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val tip = TextView(this).apply {
            text = "输入账号密码后将在后台自动登录并校验（仅本地保存），无需进入网页操作；暂不需要的部分可留空。"
            textSize = 12f
            setLineSpacing(4f, 1.15f)
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_sub))
            setPadding(0, 0, 0, (10 * density).toInt())
        }
        wrap.addView(tip)

        fun sectionLabel(lbl: String): TextView = TextView(this).apply {
            text = lbl
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_main))
            setPadding(0, (4 * density).toInt(), 0, (6 * density).toInt())
        }

        wrap.addView(sectionLabel("学校官网账号（课表 · 考试 · 一卡通 · 晨跑）"))
        val etPortalU = styledEditText("官网学号（选填）", acc?.portalUser.orEmpty())
        val etPortalP = styledEditText("官网密码（选填）", acc?.portalPass.orEmpty(), isPassword = true)
        wrap.addView(etPortalU); wrap.addView(etPortalP)

        wrap.addView(sectionLabel("电费充值账号与宿舍（查询电量 · 微信充值）"))
        val etCampusU = styledEditText("电费充值手机号/账号", acc?.campusUser.orEmpty())
        val etCampusP = styledEditText("电费充值密码", acc?.campusPass.orEmpty(), isPassword = true)
        val spCampus = styledSpinner(
            listOf("北京路校区", "枚乘路校区", "萧湖校区"),
            when (selectedElecCampus) { "beijing" -> 0; "xiaohu" -> 2; else -> 1 }
        )
        val etBldg = styledEditText("宿舍楼号（如 36 或 4，选填）", binding.etBuildingNo.text?.toString().orEmpty())
        val etRoom = styledEditText("宿舍号（如 212，选填）", binding.etAccountNo.text?.toString().orEmpty())
        wrap.addView(etCampusU); wrap.addView(etCampusP); wrap.addView(spCampus); wrap.addView(etBldg); wrap.addView(etRoom)

        if (focusCampus) {
            val targetEt = if (etCampusU.text.isNullOrBlank()) etCampusU else etCampusP
            targetEt.requestFocus()
        }

        val dlg = buildRoundedDialog(
            title = title,
            body = wrap,
            posText = "保存并后台验证",
            negText = "暂不设置",
            onCancel = {
                prefs.edit().putBoolean("wizard_done", true).apply()
            },
            wrapScroll = true
        ) {
            val pu = etPortalU.text.toString().trim()
            val pp = etPortalP.text.toString()
            val cu = etCampusU.text.toString().trim()
            val cp = etCampusP.text.toString()
            val bStr = etBldg.text.toString().trim()
            val rStr = etRoom.text.toString().trim()
            selectedElecCampus = when (spCampus.selectedItemPosition) { 0 -> "beijing"; 2 -> "xiaohu"; else -> "meicheng" }

            val portalChanged = (pu != acc?.portalUser.orEmpty()) || (pp != acc?.portalPass.orEmpty())
            val campusChanged = (cu != acc?.campusUser.orEmpty()) || (cp != acc?.campusPass.orEmpty())

            if (pu.isNotEmpty() || pp.isNotEmpty() || cu.isNotEmpty() || cp.isNotEmpty()) {
                val updated = AccountManager.SavedAccount(
                    id = acc?.id ?: "acc_${System.currentTimeMillis()}",
                    label = acc?.label?.ifBlank { pu.ifBlank { cu } } ?: pu.ifBlank { cu },
                    portalUser = pu.ifEmpty { acc?.portalUser.orEmpty() },
                    portalPass = pp.ifEmpty { acc?.portalPass.orEmpty() },
                    campusUser = cu.ifEmpty { acc?.campusUser.orEmpty() },
                    campusPass = cp.ifEmpty { acc?.campusPass.orEmpty() }
                )
                AccountManager.saveOrUpdateAccount(this, updated)
                renderSavedAccounts()
            }

            binding.etBuildingNo.setText(bStr)
            binding.etAccountNo.setText(rStr)
            prefs.edit()
                .putBoolean("wizard_done", true)
                .putString("saved_elec_campus", selectedElecCampus)
                .putString("saved_buildingNo", bStr)
                .putString("saved_accountNo", rStr)
                .apply()
            updateCampusChipsUi()
            refreshSessionStatusUi()

            val hasRoom = bStr.isNotEmpty() && rStr.isNotEmpty()
            val sessEmpty = prefs.getString("sessionToken", "").orEmpty().isEmpty()
            if (cu.isNotEmpty() && cp.isNotEmpty()) {
                if (campusChanged || sessEmpty) {
                    verifyCampusLoginHeadless(
                        startElecAfter = afterCampusSuccessStartElec || hasRoom,
                        forceResetSession = campusChanged
                    )
                } else if (afterCampusSuccessStartElec || hasRoom) {
                    startElecAutomation(autoPay = false)
                }
            } else if ((afterCampusSuccessStartElec || hasRoom) && !sessEmpty) {
                startElecAutomation(autoPay = false)
            }

            if (pu.isNotEmpty() && pp.isNotEmpty() && (portalChanged || !prefs.getBoolean("portal_logged", false))) {
                verifyPortalLoginHeadless(forceResetSession = portalChanged)
            }
        }
        dlg.setCanceledOnTouchOutside(false)
    }

    private fun verifyPortalLoginHeadless(forceResetSession: Boolean = false) {
        val acc = AccountManager.getActiveAccount(this)
        val pu = acc?.portalUser.orEmpty()
        val pp = acc?.portalPass.orEmpty()
        if (pu.isBlank() || pp.isBlank()) return
        if (forceResetSession) {
            prefs.edit().putBoolean("portal_logged", false).apply()
        }
        portalLoginVerifying = true
        portalLoginSubmitted = false
        portalLoginErrorShown = false
        binding.webPortal.removeCallbacks(portalLoginTimeoutRunnable)
        binding.webPortal.postDelayed(portalLoginTimeoutRunnable, 22000L)
        Toast.makeText(this, "正在后台验证官网账号并登录...", Toast.LENGTH_SHORT).show()
        activateHeadlessWeb(isCampus = false)
        val loginUrl = if (forceResetSession) "$PORTAL_LOGIN_URL&renew=true" else PORTAL_LOGIN_URL
        binding.webPortal.loadUrl(loginUrl)
    }

    private fun verifyCampusLoginHeadless(startElecAfter: Boolean, forceResetSession: Boolean = false) {
        val acc = AccountManager.getActiveAccount(this)
        val cu = acc?.campusUser.orEmpty()
        val cp = acc?.campusPass.orEmpty()
        if (cu.isBlank() || cp.isBlank()) return
        if (forceResetSession) {
            prefs.edit().remove("sessionToken").apply()
            campusNeedResetBeforeVerify = true
        } else {
            campusNeedResetBeforeVerify = false
        }
        campusLoginVerifying = true
        campusLoginVerifyElecAfter = startElecAfter
        campusLoginErrorShown = false
        campusLoginDeadlineMs = System.currentTimeMillis() + 20000L
        Toast.makeText(this, "正在后台验证电费充值账号密码...", Toast.LENGTH_SHORT).show()
        activateHeadlessWeb(isCampus = true)
        binding.webCampus.loadUrl(CAMPUS_URL)
        binding.webCampus.removeCallbacks(campusLoginVerifyRunnable)
        binding.webCampus.postDelayed(campusLoginVerifyRunnable, 900)
    }

    private fun notifyCampusPasswordError(reason: String) {
        if (campusLoginErrorShown) return
        campusLoginErrorShown = true
        campusLoginVerifying = false
        elecAutoActive = false
        val needElecAfter = campusLoginVerifyElecAfter || elecAutoPay
        dismissElecPayLoadingDialog()
        binding.webCampus.removeCallbacks(campusLoginVerifyRunnable)
        binding.webCampus.removeCallbacks(elecAutoRunnable)
        releaseHeadlessWeb(isCampus = true)
        refreshSessionStatusUi()
        val msg = reason.ifBlank { "电费充值账号或密码错误" }
        binding.tvElecMatchedTip.text = "登录失败：$msg"
        showRoundedMessageDialog(
            title = "电费充值密码错误",
            message = "$msg，请检查账号或密码后重新输入。",
            posText = "重新输入",
            negText = "取消"
        ) {
            showNativeLoginDialog(
                title = "电费充值登录",
                focusCampus = true,
                afterCampusSuccessStartElec = needElecAfter
            )
        }
    }

    private fun advanceCampusLoginVerify() {
        binding.webCampus.removeCallbacks(campusLoginVerifyRunnable)
        if (!campusLoginVerifying) return
        if (System.currentTimeMillis() > campusLoginDeadlineMs) {
            campusLoginVerifying = false
            releaseHeadlessWeb(isCampus = true)
            refreshSessionStatusUi()
            Toast.makeText(this, "电费账号验证超时，请核对账号密码或网络", Toast.LENGTH_LONG).show()
            return
        }
        val acc = AccountManager.getActiveAccount(this)
        val cu = acc?.campusUser.orEmpty()
        val cp = acc?.campusPass.orEmpty()
        if (cu.isBlank() || cp.isBlank()) {
            campusLoginVerifying = false
            releaseHeadlessWeb(isCampus = true)
            return
        }
        if (campusNeedResetBeforeVerify && binding.webCampus.url.orEmpty().contains("sinojy.cn")) {
            campusNeedResetBeforeVerify = false
            binding.webCampus.evaluateJavascript(
                "try{localStorage.clear();sessionStorage.clear();window.__hygxySessionToken='';location.replace(${JSONObject.quote(CAMPUS_URL)});}catch(e){}",
                null
            )
            binding.webCampus.postDelayed(campusLoginVerifyRunnable, 1000)
            return
        }
        val js = """
            (function(){
              var txt = (document.body && document.body.innerText) || '';
              var uEl = document.getElementById('userName') || document.querySelector('input[placeholder*="手机号"], input[placeholder*="账号"]');
              var pEl = document.getElementById('pwd') || document.querySelector('input[type="password"]');
              var tok = '';
              try {
                tok = window.__hygxySessionToken || localStorage.getItem('sessionToken') || sessionStorage.getItem('sessionToken') || '';
                if (!tok) {
                  var ld = localStorage.getItem('loginData') || sessionStorage.getItem('loginData') || '';
                  if (ld && ld.charAt(0) === '{') tok = JSON.parse(ld).sessionToken || '';
                }
              } catch(e) {}
              if (tok && tok !== 'null' && !(uEl && pEl)) {
                return JSON.stringify({state: 'OK', token: tok});
              }
              var toastTxt = '';
              try {
                var els = document.querySelectorAll('.am-toast-text, .ant-message, .ant-message-notice, [role="alert"], .error-tip, .err-msg');
                for (var i = 0; i < els.length; i++) {
                  var t = (els[i].innerText || '').trim();
                  if (t) toastTxt += ' ' + t;
                }
              } catch(e) {}
              var allMsg = toastTxt + ' ' + txt;
              var errM = allMsg.match(/(密码错误|密码不正确|密码有误|手机号或密码[^。\n]{0,16}|账号或密码[^。\n]{0,16}|用户名或密码[^。\n]{0,16}|账号不存在|用户不存在|登录失败[^。\n]{0,16})/);
              if (window.__hygxyVerifySubmitted && errM) {
                return JSON.stringify({state: 'ERR', msg: errM[1]});
              }
              if (uEl && pEl) {
                var nowTs = Date.now();
                if (window.__hygxyVerifyLastSubmit && nowTs - window.__hygxyVerifyLastSubmit < 4000) {
                  return JSON.stringify({state: 'WAIT'});
                }
                window.__hygxyVerifyLastSubmit = nowTs;
                window.__hygxyVerifySubmitted = true;
                var setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
                setter.call(uEl, ${JSONObject.quote(cu)});
                uEl.dispatchEvent(new Event('input', {bubbles:true}));
                setter.call(pEl, ${JSONObject.quote(cp)});
                pEl.dispatchEvent(new Event('input', {bubbles:true}));
                Array.from(document.querySelectorAll('input[type="checkbox"], .ant-checkbox-input, .am-checkbox-input')).forEach(function(cb){
                  try { if (!cb.checked) cb.click(); } catch(e) {}
                });
                var loginBtn = Array.from(document.querySelectorAll('button, [class*="login"], [class*="btn"], a, div')).find(function(b){
                  var bt = (b.innerText || b.value || '').trim().replace(/\s+/g, '');
                  var tag = b.tagName ? b.tagName.toLowerCase() : '';
                  return bt === '登录' && (tag === 'button' || (b.className && String(b.className).indexOf('btn') !== -1) || b.children.length === 0);
                });
                if (loginBtn) { try { loginBtn.click(); } catch(e) {} }
                return JSON.stringify({state: 'SUBMITTED'});
              }
              return JSON.stringify({state: 'WAIT'});
            })();
        """.trimIndent()

        binding.webCampus.evaluateJavascript(js) { raw ->
            if (!campusLoginVerifying) return@evaluateJavascript
            val clean = raw?.trim()?.trim('"')?.replace("\\\"", "\"") ?: ""
            if (clean.startsWith("{")) {
                try {
                    val o = JSONObject(clean)
                    when (o.optString("state")) {
                        "OK" -> {
                            val tok = o.optString("token", "")
                            if (tok.isNotEmpty() && tok != "null") {
                                prefs.edit().putString("sessionToken", tok).apply()
                            }
                            syncCampusLocalStorage()
                            campusLoginVerifying = false
                            val runElec = campusLoginVerifyElecAfter
                            campusLoginVerifyElecAfter = false
                            refreshSessionStatusUi()
                            Toast.makeText(this, "电费充值账号登录成功", Toast.LENGTH_SHORT).show()
                            val hasRoom = binding.etAccountNo.text?.toString()?.trim().orEmpty().isNotEmpty()
                            if (runElec && hasRoom) {
                                startElecAutomation(autoPay = false)
                            } else {
                                releaseHeadlessWeb(isCampus = true)
                            }
                            return@evaluateJavascript
                        }
                        "ERR" -> {
                            notifyCampusPasswordError(o.optString("msg", "账号或密码错误"))
                            return@evaluateJavascript
                        }
                    }
                } catch (_: Exception) {
                }
            }
            if (campusLoginVerifying) {
                binding.webCampus.postDelayed(campusLoginVerifyRunnable, 750)
            }
        }
    }

    // ==================== WebView、钩子注入与链接探测 ====================

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView(webView: WebView, isCampus: Boolean) {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            // 伪装为标准 Android Chrome 移动版 UA，去除 "; wv" 以直接通过 pay.sinojy.cn 唤起微信支付
            userAgentString = "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (currentTab == R.id.nav_portal) {
                    binding.progressBar.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
                    binding.progressBar.progress = newProgress
                }
            }

            // 兼容门户/一卡通/教务里 target="_blank" 或 window.open() 弹窗链接，强接管跳转至当前 WebView
            @SuppressLint("SetJavaScriptEnabled")
            override fun onCreateWindow(
                view: WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message?
            ): Boolean {
                val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                val tmp = WebView(this@MainActivity).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.userAgentString = settings.userAgentString?.replace("; wv", "")
                }
                var redirected = false
                fun forwardUrl(targetUrl: String?) {
                    if (redirected || targetUrl.isNullOrBlank() || targetUrl == "about:blank") return
                    redirected = true
                    appendDebugTrace("HygxyWinOpen", "forward -> $targetUrl")
                    if (targetUrl.contains("pay.sinojy.cn") && elecAutoActive) {
                        elecAutoActive = false
                        releaseHeadlessWebViews()
                        openCashierDialog(targetUrl, null)
                    } else if (!PayWebHelper.handleUrlOverride(this@MainActivity, view, targetUrl)) {
                        view?.loadUrl(targetUrl)
                    }
                    tmp.post { tmp.destroy() }
                }
                tmp.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(v: WebView?, req: WebResourceRequest?): Boolean {
                        forwardUrl(req?.url?.toString())
                        return true
                    }
                    override fun onPageStarted(v: WebView?, u: String?, favicon: android.graphics.Bitmap?) {
                        super.onPageStarted(v, u, favicon)
                        forwardUrl(u)
                    }
                }
                transport.webView = tmp
                resultMsg.sendToTarget()
                return true
            }

            override fun onJsConfirm(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
                // 避免教务退出等弹窗阻塞，使用统一圆角确认卡片
                showRoundedMessageDialog(
                    title = "网页提示",
                    message = message ?: "确认操作？",
                    posText = "确定",
                    negText = "取消",
                    onCancel = { result?.cancel() }
                ) {
                    result?.confirm()
                }
                return true
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val u = request?.url?.toString()
                if (isCampus && u != null && u.contains("pay.sinojy.cn") && elecAutoActive) {
                    appendDebugTrace("HygxyElec", "override -> in-app cashier: $u")
                    elecAutoActive = false
                    dismissElecPayLoadingDialog()
                    releaseHeadlessWeb(isCampus = true)
                    refreshSessionStatusUi()
                    openCashierDialog(u, null)
                    return true
                }
                val handled = PayWebHelper.handleUrlOverride(this@MainActivity, view, u)
                if (handled && isCampus && u != null && (u.startsWith("weixin://", true) || u.startsWith("alipays://", true))) {
                    appendDebugTrace("HygxyElec", "launched native pay app: $u")
                    elecAutoActive = false
                    dismissElecPayLoadingDialog()
                    binding.tvElecMatchedTip.text = "已拉起客户端支付，请在微信中确认付款"
                    refreshSessionStatusUi()
                }
                return handled
            }

            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                super.doUpdateVisitedHistory(view, url, isReload)
                if (isCampus && url?.contains("sinojy.cn") == true) {
                    injectCampusSessionHook()
                    syncCampusLocalStorage()
                    extractCampusDomPowerFallback()
                    PayWebHelper.injectDefaultWechatPay(view, url)
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                CookieManager.getInstance().flush()
                    if (isCampus && url?.contains("sinojy.cn") == true) {
                        injectCampusSessionHook()
                        syncCampusLocalStorage()
                        if (elecAutoActive) {
                            extractCampusDomPowerFallback()
                            autoFillLoginForm(isCampus = true, url = url)
                            PayWebHelper.injectDefaultWechatPay(view, url)
                            if (url.contains("pay.sinojy.cn")) {
                                binding.webCampus.postDelayed({
                                    if (elecAutoActive) {
                                        elecAutoActive = false
                                        releaseHeadlessWebViews()
                                        refreshSessionStatusUi()
                                        openCashierDialog(url, null)
                                    }
                                }, 400)
                            } else {
                                binding.webCampus.removeCallbacks(elecAutoRunnable)
                                binding.webCampus.postDelayed(elecAutoRunnable, 550)
                            }
                        } else {
                            autoFillLoginForm(isCampus = true, url = url)
                            PayWebHelper.injectDefaultWechatPay(view, url)
                        }
                    } else if (!isCampus && url != null) {
                        // 拦截融合门户和教务中的所有 window.open 与 _blank，使其直接在当前 WebView 跳转不丢窗口
                        view?.evaluateJavascript(
                            "(function(){try{window.open=function(u){if(u)location.href=u;return window;};document.querySelectorAll('a[target=\"_blank\"]').forEach(function(a){a.removeAttribute('target');});}catch(e){}})();",
                            null
                        )
                        if (url.contains("cas/login") || url.contains("sso/login")) {
                            autoFillLoginForm(isCampus = false, url = url)
                        } else if (url.contains("hau.edu.cn") || url.contains("msign") || url.contains("caslogin") || url.contains("webvpn")) {
                            prefs.edit().putBoolean("portal_logged", true).putBoolean("wizard_done", true).apply()
                            if (portalLoginVerifying) {
                                portalLoginVerifying = false
                                portalLoginSubmitted = false
                                binding.webPortal.removeCallbacks(portalLoginTimeoutRunnable)
                                refreshSessionStatusUi()
                                Toast.makeText(this@MainActivity, "学校官网登录成功", Toast.LENGTH_SHORT).show()
                                binding.webPortal.postDelayed({
                                    if (!headlessScheduleSync && !headlessEcardSync && !morningRunAutoSync && !eduDataAutoSync) {
                                        releaseHeadlessWeb(isCampus = false)
                                        if (currentTab != R.id.nav_portal) {
                                            maybeRunAutoDailyWeeklySyncIfNeeded()
                                        }
                                    }
                                }, 2500)
                            }
                            syncPortalEcardAndToken(url)
                            extractMorningRunIfReady(url)
                            extractEduInfoIfReady(url)
                            injectEcardRechargeHookIfNeeded(url)
                            if (currentTab == R.id.nav_portal) {
                                if (!prefs.getBoolean("morning_run_manual_logged", false) &&
                                    (url.contains("msign", ignoreCase = true) || url.contains("caslogin", ignoreCase = true)) &&
                                    !url.contains("ServiceCenter", ignoreCase = true)
                                ) {
                                    view?.evaluateJavascript(
                                        "(function(){var t=(document.body&&document.body.innerText)||'';return (t.indexOf('晨跑')!==-1||t.indexOf('当日签到')!==-1||t.indexOf('课外活动')!==-1)&&t.indexOf('统一身份认证')===-1;})();"
                                    ) { ok ->
                                        if (ok == "true") {
                                            prefs.edit().putBoolean("morning_run_manual_logged", true).apply()
                                            Toast.makeText(this@MainActivity, "已完成「阳光晨跑」官网首次登录，可返回校园查看", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                                if (!prefs.getBoolean("edu_manual_logged", false) &&
                                    (url.contains("jsxsd") || url.contains("xsMain"))
                                ) {
                                    view?.evaluateJavascript(
                                        "(function(){var t=(document.body&&document.body.innerText)||'';return (t.indexOf('学生')!==-1||t.indexOf('教学一体化')!==-1||t.indexOf('课表')!==-1||t.indexOf('考试')!==-1||document.querySelectorAll('frame,iframe').length>0)&&t.indexOf('统一身份认证')===-1;})();"
                                    ) { ok ->
                                        if (ok == "true") {
                                            prefs.edit().putBoolean("edu_manual_logged", true).apply()
                                            Toast.makeText(this@MainActivity, "已完成「教务系统」官网首次登录，可正常同步课表与考试", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                            }
                        }
                        probePortalLinks(url)
                        tryPendingPortalClick(url)
                        autoTriggerScheduleSyncIfEduPage(url)
                    }
            }

            @SuppressLint("WebViewClientOnReceivedSslError")
            override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                if (error?.url?.contains("hau.edu.cn") == true) handler?.proceed() else handler?.cancel()
            }
        }
    }

    private fun syncPortalEcardAndToken(currentUrl: String) {
        val js = """
            (function(){
              var tok = '';
              try {
                tok = localStorage.getItem('token') || localStorage.getItem('idToken') || sessionStorage.getItem('token') || sessionStorage.getItem('idToken') || '';
                if (tok && tok.charAt(0) === '{') {
                  var p = JSON.parse(tok);
                  if (p && p.data) tok = p.data;
                }
                tok = String(tok).replace(/^"|"$/g, '');
              } catch(e) {}

              var bal = '', monthSpend = '', records = [];
              try {
                var bodyTxt = (document.body && document.body.innerText) || '';
                var mBal = bodyTxt.match(/一卡通余额[\s\n¥￥]*([0-9]+(?:\.[0-9]{1,2})?)/);
                if (mBal) bal = mBal[1];
                var mMonth = bodyTxt.match(/本月消费[\s\n¥￥]*([0-9]+(?:\.[0-9]{1,2})?)/);
                if (mMonth) monthSpend = mMonth[1];
                // 仅提取一卡通「我的生活」附近包含明确金额符号(¥/￥)或负号小数的交易流水，防止误抓时间或新闻标题
                var lifeIdx = bodyTxt.indexOf('我的生活');
                var scanArea = lifeIdx >= 0 ? bodyTxt.slice(lifeIdx, lifeIdx + 1200) : bodyTxt;
                var lines = scanArea.split(/\n+/).map(function(s){ return s.trim(); }).filter(Boolean);
                for (var i = 0; i < lines.length; i++) {
                  var dtInline = lines[i].match(/^(\d{4}-\d{2}-\d{2}\s+\d{2}:\d{2}(?::\d{2})?)\s+(.+?)\s+([¥￥]\s*-?\d+(?:\.\d{1,2})?|-\d+\.\d{1,2})$/);
                  if (dtInline) {
                    records.push({ time: dtInline[1], address: dtInline[2].trim(), amount: dtInline[3].replace(/[¥￥\s]/g, '') });
                  } else if (/^\d{4}-\d{2}-\d{2}\s+\d{2}:\d{2}/.test(lines[i]) && i + 2 < lines.length) {
                    var amtM = lines[i + 2].match(/([¥￥]\s*-?\d+(?:\.\d{1,2})?|-\d+\.\d{1,2})/);
                    if (amtM && !/^\d{4}-\d{2}-\d{2}/.test(lines[i + 1])) {
                      records.push({ time: lines[i], address: lines[i + 1], amount: amtM[1].replace(/[¥￥\s]/g, '') });
                    }
                  }
                }
              } catch(e) {}
              return { token: tok, bal: bal, monthSpend: monthSpend, records: records.slice(0, 6) };
            })();
        """.trimIndent()
        binding.webPortal.evaluateJavascript(js) { raw ->
            if (raw.isNullOrBlank() || raw == "null") return@evaluateJavascript
            try {
                val obj = JSONObject(raw)
                val tok = obj.optString("token", "")
                if (tok.length > 20 && tok != "null") {
                    val prev = prefs.getString("superapp_idToken", "")
                    prefs.edit().putString("superapp_idToken", tok).apply()
                    val now = System.currentTimeMillis()
                    if (tok != prev || (!isSyncedToday("ecard") && now - lastEcardApiSyncMs > 8000L)) {
                        fetchEcardFromApiOnly(tok, silent = true)
                    }
                }
                val domBal = obj.optString("bal", "")
                val domMonth = obj.optString("monthSpend", "")
                val recArr = obj.optJSONArray("records")
                val domBalNum = domBal.toDoubleOrNull() ?: 0.0
                if (domBal.isNotEmpty() && domBalNum > 0.0) {
                    val sb = StringBuilder()
                    if (recArr != null) {
                        for (i in 0 until recArr.length()) {
                            val r = recArr.optJSONObject(i) ?: continue
                            sb.append("${r.optString("time")}  ${r.optString("address")}  ${r.optString("amount")}元\n")
                        }
                    }
                    val ed = prefs.edit().putString("ecard_balance", domBal)
                    if (domMonth.isNotEmpty()) ed.putString("ecard_month_balance", domMonth)
                    if (sb.isNotEmpty()) {
                        ed.putString("ecard_records_text", sb.toString().trim())
                    } else {
                        val oldRec = prefs.getString("ecard_records_text", "").orEmpty()
                        if (oldRec.contains("挑战赛") || Regex(":\\s*\\d+元").containsMatchIn(oldRec)) {
                            ed.remove("ecard_records_text")
                        }
                    }
                    ed.apply()
                    refreshEcardUiFromPrefs()
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun probePortalLinks(currentUrl: String) {
        // 仅在门户根目录/服务中心页抓取应用直达链接，避免在教务系统内网子框架抓到截断的 /xskb /xsxk 404 路径
        if (currentUrl.contains("jsxsd") || currentUrl.contains("xskb") || currentUrl.contains("xsxk") || currentUrl.contains("xsks")) return
        val js = """
            (function(){
              if (location.pathname.indexOf('jsxsd') !== -1 || location.pathname.indexOf('xskb') !== -1) return [];
              var res = [];
              var els = document.querySelectorAll('a[href], [data-url], .app-item, .service-item, .item, li');
              for (var i = 0; i < els.length && res.length < 220; i++) {
                var t = (els[i].innerText || els[i].title || '').trim().replace(/\s+/g, ' ');
                var rawH = els[i].getAttribute('href') || els[i].getAttribute('data-url') || '';
                if (!rawH || rawH === '#' || rawH.indexOf('javascript:') === 0) continue;
                var absH = '';
                try { absH = new URL(rawH, location.href).href; } catch(e) {}
                var isVpnPage = location.hostname.indexOf('vpn.hau.edu.cn') !== -1;
                if (isVpnPage) {
                  // WebVPN 下所有合法系统链接必然包含 /https/ 或 /http/ 或 /enlink/
                  if (absH.indexOf('vpn.hau.edu.cn/https/') === -1 && absH.indexOf('vpn.hau.edu.cn/http/') === -1 && absH.indexOf('vpn.hau.edu.cn/enlink/') === -1) {
                    continue;
                  }
                }
                if (t && absH && absH.indexOf('http') === 0 && t.length <= 40) {
                  res.push({t: t, h: absH});
                }
              }
              return res;
            })();
        """.trimIndent()
        binding.webPortal.evaluateJavascript(js) { raw ->
            if (raw.isNullOrBlank() || raw == "null") return@evaluateJavascript
            try {
                val arr = JSONArray(raw)
                val editor = prefs.edit()
                var hitCount = 0
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val title = o.optString("t")
                    val href = o.optString("h")
                    // 过滤学院网站与新闻文章 (/info/)，只保留真正的功能系统入口
                    if (href.contains("/info/") || title.contains("网站")) continue
                    when {
                        title == "教务系统" || title == "教学一体化服务平台" -> {
                            editor.putString("url_edu_home", href); hitCount++
                        }
                        title.contains("学期理论课表") || title == "我的课表" -> {
                            editor.putString("url_edu_schedule", href); hitCount++
                        }
                        title.contains("学生选课") || title.contains("选课中心") -> {
                            editor.putString("url_edu_select", href); hitCount++
                        }
                        title.contains("考试安排") -> {
                            editor.putString("url_edu_exam", href); hitCount++
                        }
                        title.contains("阳光晨跑") || title == "晨跑" -> {
                            editor.putString("url_morning_run", href); hitCount++
                        }
                        title == "一卡通" || title.contains("校园生活服务") || title == "一卡通服务" -> {
                            editor.putString("url_ecard_home", href); hitCount++
                        }
                        title.contains("校园卡充值") -> {
                            editor.putString("url_ecard_recharge", href); hitCount++
                        }
                        title.contains("交易记录") || title.contains("消费记录") -> {
                            editor.putString("url_ecard_records", href); hitCount++
                        }
                        title.contains("卡挂失") || title.contains("挂失") -> {
                            editor.putString("url_ecard_loss", href); hitCount++
                        }
                        title.contains("丢卡查询") -> {
                            editor.putString("url_ecard_lost_query", href); hitCount++
                        }
                        title.contains("用水服务") -> {
                            editor.putString("url_ecard_water", href); hitCount++
                        }
                        title.contains("校园码") -> {
                            editor.putString("url_ecard_code", href); hitCount++
                        }
                    }
                }
                if (hitCount > 0) {
                    editor.apply()
                    binding.tvPortalStatus.text = "已同步门户直达入口（含教务/一卡通/晨跑）"
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun tryPendingPortalClick(url: String) {
        if (url.contains("cas/login") || url.contains("sso/login")) return
        // 如果已进入一卡通系统且有二级菜单待点（如 卡挂失 / 交易记录 / 校园卡充值）
        val subText = pendingEcardSubText
        if (subText != null && (url.contains("ecard") || url.contains("host/open") || url.contains("webvpn"))) {
            val subJs = """
                (function(){
                  var target = ${JSONObject.quote(subText)};
                  var all = Array.from(document.querySelectorAll('a, div, span, p, li, button'));
                  var hit = all.find(function(e){
                    var t = (e.innerText || '').trim().replace(/\s+/g, '');
                    return t === target && e.offsetParent !== null;
                  }) || all.find(function(e){
                    var t = (e.innerText || '').trim();
                    return t.indexOf(target) !== -1 && t.length <= target.length + 4 && e.offsetParent !== null;
                  });
                  if (hit) { hit.click(); return true; }
                  return false;
                })();
            """.trimIndent()
            binding.webPortal.postDelayed({
                binding.webPortal.evaluateJavascript(subJs) { res ->
                    if (res == "true") pendingEcardSubText = null
                }
            }, 900)
        }

        val targetText = pendingPortalClickText ?: return
        val isPortalHome = url.contains("webvpn184ed6", ignoreCase = true) ||
            url.contains("portal.hau.edu.cn", ignoreCase = true) ||
            url.contains("main.html", ignoreCase = true) ||
            url.contains("ServiceCenter", ignoreCase = true)
        if (!isPortalHome) {
            // 已经成功跳出融合门户主页进入目标子系统
            pendingPortalClickText = null
            return
        }
        fun pollPortalNav(attempt: Int) {
            if (pendingPortalClickText != targetText || attempt > 28) return
            val js = """
                (function(){
                  var target = ${JSONObject.quote(targetText)};
                  function isVis(e) {
                    if (!e) return false;
                    try {
                      var r = e.getBoundingClientRect();
                      return r && r.width > 0 && r.height > 0;
                    } catch(err) { return true; }
                  }
                  function findVisible(keys, exactOnly) {
                    var all = Array.from(document.querySelectorAll('a, div, span, p, li, button'));
                    for (var i = 0; i < keys.length; i++) {
                      var k = keys[i];
                      var el = all.find(function(e){
                        var t = (e.innerText || '').trim().replace(/\s+/g, '');
                        return t === k && isVis(e);
                      });
                      if (!el && !exactOnly) {
                        el = all.find(function(e){
                          var t = (e.innerText || '').trim();
                          return t.indexOf(k) !== -1 && t.indexOf('网站') === -1 && t.length <= k.length + 6 && isVis(e);
                        });
                      }
                      if (el) return el;
                    }
                    return null;
                  }
                  function smartClick(el) {
                    if (!el) return;
                    try { el.scrollIntoView({block:'center'}); } catch(e) {}
                    try {
                      var cur = el, best = el;
                      for (var up = 0; up < 3 && cur && cur.parentElement; up++) {
                        cur = cur.parentElement;
                        var rect = cur.getBoundingClientRect ? cur.getBoundingClientRect() : null;
                        var len = (cur.innerText || '').trim().length;
                        if (len <= 32 && (!rect || (rect.height <= 240 && rect.width <= 360))) {
                          best = cur;
                        } else {
                          break;
                        }
                      }
                      el.click();
                      if (best !== el) {
                        best.click();
                        best.dispatchEvent(new MouseEvent('click', {bubbles:true, cancelable:true}));
                      }
                    } catch(e) { try { el.click(); } catch(err) {} }
                  }
                  var aliases = [target];
                  var deptName = '';
                  if (target.indexOf('一卡通') !== -1 || target.indexOf('校园生活服务') !== -1) {
                    aliases = ['一卡通', '校园生活服务', '一卡通服务', '校园卡'];
                    deptName = '信息化建设与管理处';
                  } else if (target.indexOf('晨跑') !== -1) {
                    aliases = ['阳光晨跑'];
                    deptName = '学生工作处';
                  } else if (target.indexOf('教务') !== -1 || target.indexOf('考试') !== -1 || target.indexOf('课表') !== -1) {
                    aliases = ['教务系统', '教学一体化服务平台'];
                    deptName = '教务处';
                  }
                  var direct = findVisible(aliases, true) || findVisible(aliases, false);
                  if (direct) {
                    var dt = (direct.innerText || '').trim();
                    smartClick(direct);
                    return 'CLICKED:' + dt;
                  }
                  if (deptName && !window.__hygxyDeptClicked) {
                    var dep = findVisible([deptName], false);
                    if (dep) {
                      window.__hygxyDeptClicked = true;
                      smartClick(dep);
                      return 'CLICKED_DEPT:' + deptName;
                    }
                  }
                  var sc = findVisible(['服务中心'], true) || findVisible(['服务中心'], false);
                  if (sc && !window.__hygxyScClicked) {
                    window.__hygxyScClicked = true;
                    smartClick(sc);
                    return 'CLICKED_SC';
                  }
                  return 'WAIT';
                })();
            """.trimIndent()
            binding.webPortal.evaluateJavascript(js) { res ->
                val clean = res?.trim()?.trim('"').orEmpty()
                appendDebugTrace("HygxyPortal", "nav target=$targetText attempt=$attempt res=$clean")
                binding.webPortal.postDelayed({ pollPortalNav(attempt + 1) }, 750)
            }
        }
        binding.webPortal.postDelayed({ pollPortalNav(1) }, 700)
    }

    private fun openPortalSmartService(prefKey: String, clickText: String, fallbackUrl: String, ecardSubText: String? = null) {
        pendingEcardSubText = ecardSubText
        val saved = prefs.getString(prefKey, "").orEmpty()
        val isEcardReq = fallbackUrl == PortalApiClient.URL_ECARD_HOME || ecardSubText != null
        val isValidVpnUrl = saved.startsWith("https://vpn.hau.edu.cn/https/") ||
            saved.startsWith("https://vpn.hau.edu.cn/http/") ||
            saved.startsWith("https://vpn.hau.edu.cn/enlink/")
        if (isValidVpnUrl && !saved.contains("/info/")) {
            pendingPortalClickText = null
            showBrowserTab(campusMode = false, targetUrl = saved, title = clickText)
        } else if (isEcardReq) {
            // 优先走已登录官网首页 -> 最近使用/服务中心「一卡通」免重登进入，如已在首页找不到再备选 cas-new
            pendingPortalClickText = "一卡通"
            showBrowserTab(campusMode = false, targetUrl = PORTAL_URL, title = clickText)
        } else {
            // 查课表 / 选课 / 考试 / 阳光晨跑：一律走官网服务中心自动点击进入，杜绝 404 和重登
            pendingPortalClickText = clickText
            showBrowserTab(campusMode = false, targetUrl = PORTAL_URL, title = clickText)
        }
    }

    // ==================== 教务 1~20 周全自动抓取引擎 ====================

    private fun autoTriggerScheduleSyncIfEduPage(url: String) {
        if (url.contains("cas/login") || url.contains("sso/login")) return
        if (!headlessScheduleSync && isSyncedThisWeek("schedule") && ScheduleManager.getCourses(this).isNotEmpty()) return
        val now = System.currentTimeMillis()
        if (now - lastAutoScheduleSyncMs < 12000L) return

        val detectJs = """
            (function(){
              function hasSchedule(win) {
                try {
                  var txt = (win.document.body && win.document.body.innerText) || '';
                  if (txt.indexOf('学期理论课表') !== -1 || txt.indexOf('放大时间模式') !== -1 ||
                      txt.indexOf('我的课表') !== -1 || txt.indexOf('默认节次模式') !== -1 ||
                      txt.indexOf('第一大节') !== -1 || txt.indexOf('01,02小节') !== -1) return true;
                  var frames = win.document.querySelectorAll('iframe, frame');
                  for (var i = 0; i < frames.length; i++) {
                    if (frames[i].contentWindow && hasSchedule(frames[i].contentWindow)) return true;
                  }
                } catch(e) {}
                return false;
              }
              return hasSchedule(window);
            })();
        """.trimIndent()
        binding.webPortal.postDelayed({
            binding.webPortal.evaluateJavascript(detectJs) { raw ->
                if (raw == "true") {
                    lastAutoScheduleSyncMs = System.currentTimeMillis()
                    grabScheduleFromEduWeb(manual = false)
                }
            }
        }, 1200)
    }

    inner class EduBridge {
        @JavascriptInterface
        fun onPortalCredentials(user: String, pass: String) {
            if (user.isBlank() || pass.isBlank()) return
            runOnUiThread {
                val cur = AccountManager.getActiveAccount(this@MainActivity)
                val updated = AccountManager.SavedAccount(
                    id = cur?.id ?: "acc_${System.currentTimeMillis()}",
                    label = cur?.label?.ifBlank { user } ?: user,
                    portalUser = user,
                    portalPass = pass,
                    campusUser = cur?.campusUser ?: "",
                    campusPass = cur?.campusPass ?: ""
                )
                AccountManager.saveOrUpdateAccount(this@MainActivity, updated)
                renderSavedAccounts()
            }
        }

        @JavascriptInterface
        fun onPortalLoginSubmitted() {
            runOnUiThread { portalLoginSubmitted = true }
        }

        @JavascriptInterface
        fun onPortalLoginError(errMsg: String) {
            runOnUiThread {
                if (portalLoginErrorShown) return@runOnUiThread
                portalLoginErrorShown = true
                val wasHeadlessOrVerifying = portalLoginVerifying || headlessPortalActive || headlessScheduleSync || headlessEcardSync || morningRunAutoSync || eduDataAutoSync
                portalLoginVerifying = false
                portalLoginSubmitted = false
                headlessScheduleSync = false
                headlessEcardSync = false
                morningRunAutoSync = false
                eduDataAutoSync = false
                binding.webPortal.removeCallbacks(portalLoginTimeoutRunnable)
                binding.webPortal.removeCallbacks(scheduleSyncTimeoutRunnable)
                binding.webPortal.removeCallbacks(ecardSyncTimeoutRunnable)
                binding.webPortal.removeCallbacks(eduSyncTimeoutRunnable)
                pendingScheduleAfterEdu = false
                if (wasHeadlessOrVerifying) {
                    releaseHeadlessWeb(isCampus = false)
                }
                prefs.edit().putBoolean("portal_logged", false).apply()
                refreshSessionStatusUi()
                val detail = errMsg.trim().ifEmpty { "学号或密码错误" }
                showRoundedMessageDialog(
                    title = "学校官网密码错误",
                    message = "官网统一认证登录失败（$detail），请重新输入学号和密码。",
                    posText = "重新输入",
                    negText = "取消"
                ) {
                    showNativeLoginDialog(title = "学校官网登录", focusCampus = false)
                }
            }
        }

        @JavascriptInterface
        fun onWeekProgress(week: Int, total: Int) {
            runOnUiThread {
                binding.tvWebTitle.text = "自动同步第 $week/$total 周课表..."
            }
        }

        @JavascriptInterface
        fun onScheduleScrapeResult(jsonStr: String, manual: Boolean) {
            runOnUiThread {
                binding.tvWebTitle.text = "淮安大学 · 教务系统"
                try {
                    val arr = JSONArray(jsonStr)
                    if (arr.length() == 0) {
                        if (manual) {
                            Toast.makeText(this@MainActivity, "未检测到课表表格，请进入教务「我的课表 / 学期理论课表」后再试", Toast.LENGTH_LONG).show()
                        }
                        return@runOnUiThread
                    }
                    val palette = listOf("#3B82F6", "#10B981", "#F59E0B", "#8B5CF6", "#EC4899", "#06B6D4")
                    data class Key(val name: String, val room: String, val teacher: String, val day: Int, val slot: Int)
                    val merged = linkedMapOf<Key, MutableSet<Int>>()
                    val labelMap = mutableMapOf<Key, String>()
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        val name = ScheduleManager.cleanCourseField(o.optString("name"))
                        if (ScheduleManager.isCorruptedCourseName(name)) continue
                        val room = ScheduleManager.cleanCourseField(o.optString("room"))
                        val teacher = ScheduleManager.cleanCourseField(o.optString("teacher"))
                        val day = o.optInt("day", 1).coerceIn(1, 7)
                        val slot = o.optInt("slot", 1).coerceIn(1, 5)
                        val exactWeek = o.optInt("exactWeek", 0)
                        val weekExpr = o.optString("weekExpr", "").trim()
                        val k = Key(name, room, teacher, day, slot)
                        val set = merged.getOrPut(k) { sortedSetOf() }
                        if (exactWeek in 1..ScheduleManager.MAX_WEEK) {
                            set.add(exactWeek)
                        } else if (exactWeek == 0) {
                            set.addAll(ScheduleManager.parseWeeksExpression(weekExpr))
                            if (weekExpr.isNotBlank()) labelMap[k] = weekExpr
                        }
                    }
                    val result = merged.entries.mapIndexedNotNull { idx, (k, weeksSet) ->
                        val wList = weeksSet.filter { it in 1..ScheduleManager.MAX_WEEK }.sorted()
                        if (wList.isEmpty()) return@mapIndexedNotNull null
                        val label = labelMap[k] ?: formatWeeksLabel(wList)
                        ScheduleManager.CourseItem(
                            name = k.name,
                            room = k.room,
                            teacher = k.teacher,
                            dayOfWeek = k.day,
                            startSlot = k.slot,
                            weeks = wList,
                            weekLabel = label,
                            colorHex = palette[idx % palette.size]
                        )
                    }
                    if (result.isEmpty()) {
                        if (manual && !headlessScheduleSync) {
                            Toast.makeText(this@MainActivity, "未解析到 1-18 周有效课程，请打开教务「学期理论课表（周次选全部）」后再试", Toast.LENGTH_LONG).show()
                        }
                        return@runOnUiThread
                    }
                    val wasHeadless = headlessScheduleSync
                    val wasSilent = headlessScheduleSyncSilent
                    headlessScheduleSync = false
                    headlessScheduleSyncSilent = false
                    binding.webPortal.removeCallbacks(scheduleSyncTimeoutRunnable)
                    ScheduleManager.saveCourses(this@MainActivity, result)
                    markSyncedThisWeek("schedule")
                    renderScheduleGrid()
                    renderTodayTab()
                    if (CourseAlarmHelper.isEnabled(this@MainActivity)) {
                        binding.tvRemindStatus.text = CourseAlarmHelper.scheduleNextReminder(this@MainActivity)
                    }
                    val count = ScheduleManager.getCourses(this@MainActivity).size
                    if (!wasHeadless || !wasSilent) {
                        Toast.makeText(
                            this@MainActivity,
                            if (wasHeadless) "已在后台自动同步 $count 门全学期课程" else "已自动导入 $count 门课程（1-18周动态同步）",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                    if (wasHeadless) {
                        releaseHeadlessWeb(isCampus = false)
                    } else if (manual) {
                        binding.bottomNav.selectedItemId = R.id.nav_schedule
                    }
                } catch (e: Exception) {
                    if (manual) Toast.makeText(this@MainActivity, "课表解析失败：${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
        @JavascriptInterface
        fun onMorningRunData(jsonStr: String) {
            runOnUiThread {
                morningRunAutoSync = false
                appendDebugTrace("HygxyRun", "parsed=$jsonStr")
                try {
                    val o = JSONObject(jsonStr)
                    if (o.optString("status") == "NEED_LOGIN") {
                        val acc = AccountManager.getActiveAccount(this@MainActivity)
                        val hasPortalCreds = !acc?.portalUser.isNullOrBlank() && !acc?.portalPass.isNullOrBlank()
                        if (!morningRunAuthRetried && hasPortalCreds) {
                            morningRunAuthRetried = true
                            morningRunAutoSync = true
                            portalLoginSubmitted = false
                            activateHeadlessWeb(isCampus = false)
                            pendingPortalClickText = "阳光晨跑"
                            binding.webPortal.loadUrl(PORTAL_LOGIN_URL)
                            return@runOnUiThread
                        }
                        releaseHeadlessWeb(isCampus = false)
                        showRoundedMessageDialog(
                            title = "需要登录学校官网",
                            message = "官网登录状态已失效，请输入学校官网学号和密码进行后台自动登录。",
                            posText = "去输入",
                            negText = "取消"
                        ) {
                            showNativeLoginDialog(title = "学校官网登录", focusCampus = false)
                        }
                        return@runOnUiThread
                    }
                    val validCount = o.optString("validCount", "")
                    val totalDist = o.optString("distance", "")
                    val statusMsg = o.optString("statusMsg", "")
                    val recordsText = o.optString("recordsText", "")
                    val activityText = o.optString("activityText", "")
                    val runHistSum = o.optString("runHistorySummary", "")
                    val actHistSum = o.optString("actHistorySummary", "")
                    val rawSummary = o.optString("rawSummary", "")
                    if (o.optString("runToday").isNotEmpty()) prefs.edit().putString("run_today_status", o.optString("runToday")).apply()
                    if (o.optString("runReq").isNotEmpty()) prefs.edit().putString("run_req_text", o.optString("runReq")).apply()
                    if (o.optString("needRun").isNotEmpty()) prefs.edit().putString("run_need_flag", o.optString("needRun")).apply()
                    if (o.optString("actToday").isNotEmpty()) prefs.edit().putString("act_today_status", o.optString("actToday")).apply()
                    if (o.optString("actReq").isNotEmpty()) prefs.edit().putString("act_req_text", o.optString("actReq")).apply()
                    if (o.optString("needAct").isNotEmpty()) prefs.edit().putString("act_need_flag", o.optString("needAct")).apply()
                    val ed = prefs.edit()
                        .putString("run_status_msg", statusMsg.ifEmpty { "已同步官网实时晨跑数据" })
                    if (runHistSum.isNotEmpty()) ed.putString("run_history_summary", runHistSum)
                    if (actHistSum.isNotEmpty()) ed.putString("act_history_summary", actHistSum)
                    if (recordsText.isNotEmpty()) {
                        ed.putString("run_records_text", recordsText)
                    } else if (rawSummary.isNotEmpty()) {
                        ed.putString("run_records_text", rawSummary)
                    }
                    if (activityText.isNotEmpty()) {
                        ed.putString("activity_records_text", activityText)
                    }
                    ed.apply()
                    markSyncedToday("morning_run")
                    refreshMorningRunUiFromPrefs()
                    releaseHeadlessWebViews()
                    Toast.makeText(this@MainActivity, "阳光晨跑与活动数据已更新", Toast.LENGTH_SHORT).show()
                } catch (_: Exception) {
                }
            }
        }

        @JavascriptInterface
        fun onEcardProbe(tag: String, info: String) {
            android.util.Log.i("HygxyEcard", "$tag -> $info")
        }

        @JavascriptInterface
        fun onEduExtraData(kind: String, text: String) {
            runOnUiThread {
                eduDataAutoSync = false
                binding.webPortal.removeCallbacks(eduSyncTimeoutRunnable)
                android.util.Log.i("HygxyEdu", "$kind => ${text.take(260)}")
                if (kind == "exam" && text.isNotBlank()) {
                    prefs.edit().putString("edu_exams_text", text).apply()
                    markSyncedToday("edu")
                } else if (kind == "select" && text.isNotBlank()) {
                    prefs.edit().putString("edu_select_text", text).apply()
                    markSyncedToday("edu")
                }
                refreshEduCenterUiFromPrefs()
                renderTodayTab()
                releaseHeadlessWebViews()
                maybeRunPendingScheduleAfterEdu()
            }
        }
    }

    private fun formatWeeksLabel(weeks: List<Int>): String {
        if (weeks.isEmpty()) return "1-${ScheduleManager.MAX_WEEK}周"
        if (weeks.size == 1) return "第${weeks[0]}周"
        val isContiguous = weeks.zipWithNext().all { (a, b) -> b - a == 1 }
        return if (isContiguous) "${weeks.first()}-${weeks.last()}周" else "${weeks.first()}..${weeks.last()}周(共${weeks.size}周)"
    }

    private fun grabScheduleFromEduWeb(manual: Boolean) {
        if (manual) Toast.makeText(this, "正在扫描教务全学期课表（1-18周）...", Toast.LENGTH_SHORT).show()
        val js = """
            (function(){
              var isManual = ${if (manual) "true" else "false"};
              function collectDocs(win) {
                var docs = [];
                try { if (win.document) docs.push(win.document); } catch(e) {}
                try {
                  var frames = win.document.querySelectorAll('iframe, frame');
                  for (var i = 0; i < frames.length; i++) {
                    try {
                      var st = win.getComputedStyle ? win.getComputedStyle(frames[i]) : null;
                      var visible = (!st || (st.display !== 'none' && st.visibility !== 'hidden')) && frames[i].offsetWidth > 20 && frames[i].offsetHeight > 20;
                      if (visible && frames[i].contentWindow) {
                        docs = docs.concat(collectDocs(frames[i].contentWindow));
                      }
                    } catch(e) {}
                  }
                } catch(e) {}
                return docs;
              }
              function parseDay(txt) {
                if (/星期一|周一/.test(txt)) return 1;
                if (/星期二|周二/.test(txt)) return 2;
                if (/星期三|周三/.test(txt)) return 3;
                if (/星期四|周四/.test(txt)) return 4;
                if (/星期五|周五/.test(txt)) return 5;
                if (/星期六|周六/.test(txt)) return 6;
                if (/星期日|星期天|周日/.test(txt)) return 7;
                return 0;
              }
              function parseSlot(txt) {
                var t = txt.replace(/\s+/g, '');
                if (/第一大节|01,02|01-02|1-2|1~2|08:00|^1\(/.test(t)) return 1;
                if (/第二大节|03,04|03-04|3-4|3~4|10:00|^2\(/.test(t)) return 2;
                if (/第三大节|05,06|05-06|5-6|5~6|14:00|^3\(/.test(t)) return 3;
                if (/第四大节|07,08|07-09|7-8|7~8|16:00|^4\(/.test(t)) return 4;
                if (/第五大节|10,11|10-12|9-10|9~10|19:00|^5\(/.test(t)) return 5;
                if (/^1$/.test(t)) return 1;
                if (/^2$/.test(t)) return 2;
                if (/^3$/.test(t)) return 3;
                if (/^4$/.test(t)) return 4;
                if (/^5$/.test(t)) return 5;
                return 0;
              }
              function getVisibleText(node) {
                // 绝对禁止读取 a[title]（强智把 <p>课程学分：3<br/></p> 放里面会导致乱码）
                // 但保留读取强智 <font title="老师/周次(节次)/教室"> 精准结构
                var clone = node.cloneNode(true);
                var html = clone.innerHTML || '';
                html = html.replace(/<br\s*\/?>/gi, '\n')
                           .replace(/<\/(p|div|li|tr|h\d)>/gi, '\n')
                           .replace(/<(font|span)[^>]*title\s*=\s*["'][^"']*["'][^>]*>/gi, '\n$&')
                           .replace(/<\/(font|span)>/gi, '</$1>\n')
                           .replace(/<hr[^>]*>/gi, '\n----------\n')
                           .replace(/<[^>]+>/g, '');
                var tmp = document.createElement('div');
                tmp.innerHTML = html;
                var txt = (tmp.textContent || tmp.innerText || '').trim();
                // 处理单元格窄导致的换行，如 [05-06\n节] 或 （考研教室\n）
                txt = txt.replace(/([^\n])\n([^\n]{0,8}节\])/g, '$1$2');
                return txt;
              }
              function isTeacherLine(line) {
                if (!line || /\d/.test(line) || /分组|节|周|教室|空间|楼|场|馆|实验室|中心/.test(line)) return false;
                var parts = line.split(/[,，、]/);
                return parts.length >= 1 && parts.every(function(p){
                  var s = p.trim();
                  return s.length >= 2 && s.length <= 5 && /^[\u4e00-\u9fa5·]+$/.test(s);
                });
              }
              function cleanCourseTitle(s) {
                return s.replace(/[★◆●\[\]]/g, '')
                        .replace(/\s+[PO]$/i, '')
                        .replace(/(?:课程学分|课程属性|课程性质|分组名)[：:].*/g, '')
                        .trim();
              }
              function parseCellBlocks(cell, dIdx, rowSlot, exactWeek) {
                var res = [];
                var targetEl = cell.querySelector('.kbcontent') || cell;
                // 若存在强智原生 font[title] 精准标签（学期理论课表标准 DOM），优先精准提取
                var fullText = getVisibleText(targetEl);
                if (!fullText || fullText.length < 2) return res;

                var chunks = fullText.split(/\n\s*-{3,}\s*\n/);
                for (var ci = 0; ci < chunks.length; ci++) {
                  var lines = chunks[ci].split(/[\r\n]+/).map(function(x){ return x.trim(); }).filter(function(x){
                    return x.length > 0 && !/^-{3,}$/.test(x) && !/^(课程学分|课程属性|课程性质)[：:]/.test(x);
                  });
                  if (lines.length === 0) continue;

                  // 合并被意外折行的 [xx-yy节] 或 括号
                  var mergedLines = [];
                  for (var li = 0; li < lines.length; li++) {
                    var cur = lines[li];
                    if (mergedLines.length > 0 && (/^节\]$/.test(cur) || /^[\d,-]+节\]$/.test(cur) || /^室）$/.test(cur) || /^）$/.test(cur))) {
                      mergedLines[mergedLines.length - 1] += cur;
                    } else {
                      mergedLines.push(cur);
                    }
                  }
                  lines = mergedLines;

                  var anchorIdx = -1;
                  var anchorWeek = '';
                  var anchorSlot = rowSlot;
                  for (var li = 0; li < lines.length; li++) {
                    var am = lines[li].match(/^(.+?(?:\([单双]?周\)|（[单双]?周）|周))\s*\[(\d{2})[^\]]*节\]$/);
                    if (am) {
                      anchorIdx = li;
                      anchorWeek = am[1];
                      var startSec = parseInt(am[2], 10);
                      if (startSec >= 1 && startSec <= 2) anchorSlot = 1;
                      else if (startSec <= 4) anchorSlot = 2;
                      else if (startSec <= 6) anchorSlot = 3;
                      else if (startSec <= 9) anchorSlot = 4;
                      else anchorSlot = 5;
                      break;
                    }
                  }

                  var cname = '', teacher = '', room = '', weekExpr = '';
                  if (anchorIdx >= 1) {
                    weekExpr = anchorWeek;
                    var pre = lines.slice(0, anchorIdx);
                    var post = lines.slice(anchorIdx + 1);
                    if (pre.length >= 2 && isTeacherLine(pre[pre.length - 1])) {
                      teacher = pre.pop();
                    }
                    cname = cleanCourseTitle(pre.join(''));
                    room = post.join('');
                  } else {
                    cname = cleanCourseTitle(lines[0]);
                    var joined = lines.join(' ');
                    var wm = joined.match(/(\d+(?:-\d+)?(?:,\d+(?:-\d+)?)*\s*[（(]?[单双]?周[)）]?)/);
                    if (wm) weekExpr = wm[1];
                    for (var k = 1; k < lines.length; k++) {
                      if (!teacher && isTeacherLine(lines[k])) { teacher = lines[k]; }
                      else if (!/周/.test(lines[k]) && lines[k] !== cname) { room += lines[k]; }
                    }
                  }

                  if (!cname || cname.length < 2 || /^(周一|周二|周三|周四|周五|周六|周日|星期|周\/节次|节次|时间|午休|晚休|备注)/.test(cname)) continue;
                  res.push({
                    name: cname.slice(0, 32),
                    room: room.slice(0, 22),
                    teacher: teacher.slice(0, 16),
                    day: dIdx,
                    slot: anchorSlot,
                    exactWeek: weekExpr ? 0 : (exactWeek || 0),
                    weekExpr: weekExpr
                  });
                }
                return res;
              }
              function extractFromDocs(exactWeek) {
                var items = [];
                var docs = collectDocs(window);
                for (var d = 0; d < docs.length; d++) {
                  var tables = docs[d].querySelectorAll('table');
                  for (var t = 0; t < tables.length; t++) {
                    var rows = tables[t].querySelectorAll('tr');
                    if (rows.length < 4) continue;
                    var colDay = {};
                    for (var hr = 0; hr < Math.min(2, rows.length); hr++) {
                      var hc = rows[hr].querySelectorAll('th, td');
                      for (var c = 0; c < hc.length; c++) {
                        var day = parseDay(hc[c].innerText || '');
                        if (day > 0) colDay[c] = day;
                      }
                      if (Object.keys(colDay).length >= 5) break;
                    }
                    if (Object.keys(colDay).length < 4) continue;
                    var dataRowIdx = 0;
                    for (var r = 1; r < rows.length; r++) {
                      var cells = rows[r].querySelectorAll('th, td');
                      if (cells.length < 2) continue;
                      var c0 = (cells[0].innerText || '').trim();
                      if (/星期|周\/节次|备注|整体调课/.test(c0)) continue;
                      dataRowIdx++;
                      var rowSlot = parseSlot(c0);
                      if (!rowSlot && dataRowIdx >= 1 && dataRowIdx <= 5) rowSlot = dataRowIdx;
                      if (!rowSlot) continue;
                      for (var c = 0; c < cells.length; c++) {
                        var dIdx = colDay[c];
                        if (!dIdx) continue;
                        items = items.concat(parseCellBlocks(cells[c], dIdx, rowSlot, exactWeek));
                      }
                    }
                  }
                }
                return items;
              }

              var docs = collectDocs(window);

              // 0) 如果停在教务「个人中心」且右边常用操作有「学期理论课表」但尚未打开总表，先自动点进「学期理论课表」
              var hasTheoryTable = docs.some(function(doc){
                var txt = (doc.body && doc.body.innerText) || '';
                return txt.indexOf('第一大节') !== -1 || /\d+-\d+\([单双]?周\)\[\d{2}-\d{2}/.test(txt);
              });
              if (!hasTheoryTable) {
                for (var d = 0; d < docs.length; d++) {
                  var els = Array.from(docs[d].querySelectorAll('a, div, span, li, p'));
                  var btnTheory = els.find(function(e){
                    var t = (e.innerText || '').replace(/\s+/g, '');
                    return t === '学期理论课表' && e.offsetParent !== null;
                  });
                  if (btnTheory) {
                    btnTheory.click();
                    setTimeout(function(){
                      docs = collectDocs(window);
                      var afterRes = extractFromDocs(0);
                      if (afterRes.length > 0) HygxyEduBridge.onScheduleScrapeResult(JSON.stringify(afterRes), isManual);
                    }, 1250);
                    return;
                  }
                }
              }

              // 1) 若强智《学期理论课表》周次下拉框有「(全部)」，先切到「(全部)」并自动触发查询再一次读出 1-20 周！
              for (var d = 0; d < docs.length; d++) {
                var sels = docs[d].querySelectorAll('select');
                for (var s = 0; s < sels.length; s++) {
                  var sel = sels[s];
                  var opts = Array.from(sel.options || []);
                  var allOpt = opts.find(function(o){ return /全部/.test(o.text); });
                  var hasWeeks = opts.filter(function(o){ return /^\d+$|^第?\d+周$/.test(o.text.trim()); }).length >= 8;
                  if (allOpt && hasWeeks) {
                    if (sel.value !== allOpt.value) {
                      sel.value = allOpt.value;
                      sel.dispatchEvent(new Event('change', {bubbles:true}));
                      var qBtn = docs[d].querySelector('input[value*="查询"], button');
                      if (qBtn && /查询|确定/.test(qBtn.value || qBtn.innerText || '')) try { qBtn.click(); } catch(e) {}
                      setTimeout(function(){
                        var allRes = extractFromDocs(0);
                        HygxyEduBridge.onScheduleScrapeResult(JSON.stringify(allRes), isManual);
                      }, 1050);
                      return;
                    } else {
                      var allResNow = extractFromDocs(0);
                      HygxyEduBridge.onScheduleScrapeResult(JSON.stringify(allResNow), isManual);
                      return;
                    }
                  }
                }
              }

              // 2) 若只有单周下拉框（无「全部」选项），遍历抓取 1..20 周
              var weekSelect = null;
              for (var d = 0; d < docs.length; d++) {
                var sels = docs[d].querySelectorAll('select');
                for (var s = 0; s < sels.length; s++) {
                  var opts = Array.from(sels[s].options || []);
                  if (opts.filter(function(o){ return /第?\s*\d+\s*周/.test(o.text); }).length >= 5) {
                    weekSelect = sels[s]; break;
                  }
                }
                if (weekSelect) break;
              }
              if (weekSelect) {
                var weekOpts = Array.from(weekSelect.options).filter(function(o){
                  var m = o.text.match(/\d+/);
                  return m && parseInt(m[0],10) >= 1 && parseInt(m[0],10) <= 20;
                });
                var allItems = [], idx = 0;
                function stepSel() {
                  if (idx >= weekOpts.length) {
                    HygxyEduBridge.onScheduleScrapeResult(JSON.stringify(allItems), isManual);
                    return;
                  }
                  var opt = weekOpts[idx++];
                  var wNum = parseInt(opt.text.match(/\d+/)[0], 10);
                  HygxyEduBridge.onWeekProgress(wNum, weekOpts.length);
                  weekSelect.value = opt.value;
                  weekSelect.dispatchEvent(new Event('change', {bubbles: true}));
                  setTimeout(function(){
                    allItems = allItems.concat(extractFromDocs(wNum));
                    stepSel();
                  }, 550);
                }
                stepSel();
                return;
              }

              // 3) 教学一体化服务平台「我的课表」：按日期框切第 1..18 周
              var dateInput = null, curW = 0, totalW = 18;
              for (var d = 0; d < docs.length; d++) {
                var bodyTxt = (docs[d].body && docs[d].body.innerText) || '';
                var wm = bodyTxt.match(/第\s*(\d+)\s*周\s*\/\s*(\d+)\s*周/);
                if (wm) {
                  curW = parseInt(wm[1], 10);
                  totalW = Math.min(18, Math.max(16, parseInt(wm[2], 10)));
                }
                var inputs = docs[d].querySelectorAll('input');
                for (var ii = 0; ii < inputs.length; ii++) {
                  if (/^\d{4}-\d{2}-\d{2}$/.test((inputs[ii].value || '').trim())) {
                    dateInput = inputs[ii]; break;
                  }
                }
                if (dateInput && curW > 0) break;
              }

              var curItems = extractFromDocs(curW || 0);
              var hasExplicitWeek = curItems.some(function(it){ return it.weekExpr && it.weekExpr.length > 0; });
              if (hasExplicitWeek || curItems.length >= 6 && !dateInput) {
                HygxyEduBridge.onScheduleScrapeResult(JSON.stringify(curItems), isManual);
                return;
              }

              if (dateInput && curW > 0) {
                var baseDate = new Date(dateInput.value.trim() + 'T00:00:00');
                var collected = [];
                var w = 1;
                function fmtDate(dt) {
                  var y = dt.getFullYear();
                  var m = ('0' + (dt.getMonth() + 1)).slice(-2);
                  var dd = ('0' + dt.getDate()).slice(-2);
                  return y + '-' + m + '-' + dd;
                }
                function stepDate() {
                  if (w > totalW) {
                    dateInput.value = fmtDate(baseDate);
                    dateInput.dispatchEvent(new Event('change', {bubbles:true}));
                    HygxyEduBridge.onScheduleScrapeResult(JSON.stringify(collected), isManual);
                    return;
                  }
                  var wk = w++;
                  HygxyEduBridge.onWeekProgress(wk, totalW);
                  var targetDt = new Date(baseDate.getTime() + (wk - curW) * 7 * 86400000);
                  dateInput.value = fmtDate(targetDt);
                  dateInput.dispatchEvent(new Event('input', {bubbles:true}));
                  dateInput.dispatchEvent(new Event('change', {bubbles:true}));
                  if (dateInput.onchange) try { dateInput.onchange(); } catch(e) {}
                  // 自动点选教学一体化日历浮层右下角「确定」按钮才会真正切换周！
                  var okBtns = Array.from((dateInput.ownerDocument || document).querySelectorAll('td, button, a, div, span, input'));
                  var okBtn = okBtns.find(function(b){
                    var txt = (b.innerText || b.value || '').trim();
                    return txt === '确定' && b.offsetParent !== null;
                  });
                  if (okBtn) try { okBtn.click(); } catch(e) {}
                  setTimeout(function(){
                    collected = collected.concat(extractFromDocs(wk));
                    stepDate();
                  }, 650);
                }
                stepDate();
                return;
              }

              HygxyEduBridge.onScheduleScrapeResult(JSON.stringify(curItems), isManual);
            })();
        """.trimIndent()
        binding.webPortal.evaluateJavascript(js, null)
    }

    private fun showScheduleImportOptionsDialog() {
        val options = arrayOf(
            "从教务「学期理论课表」自动全量抓取（推荐·免Key）",
            "当前教务网页总课表 -> AI 智能划分导入（支持 DeepSeek/GPT）",
            "选总课表截图，调用 AI 识图导入（GPT / Qwen-VL / 硅基）",
            "粘贴课表文本，调用 AI 整理导入（支持 DeepSeek / GPT）",
            "配置主流 AI API（DeepSeek / GPT / 通义千问）",
            "手动添加单门课程"
        )
        showRoundedChoiceDialog("导入 1-20 周动态课表", options) { which ->
            when (which) {
                0 -> syncScheduleHeadless(force = true)
                1 -> splitCurrentEduWebWithAi()
                2 -> {
                    val cfg = AiScheduleImporter.getConfig(this)
                    if (cfg.apiKey.isBlank()) {
                        Toast.makeText(this, "请先选择模型预设并填写 API Key", Toast.LENGTH_LONG).show()
                        showAiConfigDialog(afterSavePickImage = true)
                    } else {
                        pickScheduleImageLauncher.launch("image/*")
                    }
                }
                3 -> {
                    val cfg = AiScheduleImporter.getConfig(this)
                    if (cfg.apiKey.isBlank()) {
                        Toast.makeText(this, "请先配置 DeepSeek / GPT API Key", Toast.LENGTH_LONG).show()
                        showAiConfigDialog(afterSavePickImage = false)
                    } else {
                        showAiTextImportDialog()
                    }
                }
                4 -> showAiConfigDialog(afterSavePickImage = false)
                5 -> showAddCourseDialog()
            }
        }
    }

    private fun splitCurrentEduWebWithAi() {
        val cfg = AiScheduleImporter.getConfig(this)
        if (cfg.apiKey.isBlank()) {
            Toast.makeText(this, "请先配置 DeepSeek / GPT 等 AI API Key", Toast.LENGTH_LONG).show()
            showAiConfigDialog(afterSavePickImage = false)
            return
        }
        val js = """
            (function(){
              function collectText(win) {
                var out = '';
                try {
                  var tables = win.document.querySelectorAll('table');
                  for (var i = 0; i < tables.length; i++) {
                    var t = (tables[i].innerText || '').trim();
                    if (t.indexOf('星期一') !== -1 || t.indexOf('第一大节') !== -1) out += t + '\n';
                  }
                  var frames = win.document.querySelectorAll('iframe, frame');
                  for (var f = 0; f < frames.length; f++) {
                    if (frames[f].contentWindow) out += collectText(frames[f].contentWindow);
                  }
                } catch(e) {}
                return out;
              }
              return collectText(window).trim();
            })();
        """.trimIndent()
        binding.webPortal.evaluateJavascript(js) { raw ->
            val clean = raw?.trim()?.trim('"')
                ?.replace("\\n", "\n")
                ?.replace("\\t", " ")
                ?.replace("\\\"", "\"")
                .orEmpty()
            if (clean.length < 20) {
                Toast.makeText(this, "当前未检测到网页课表，正在转为后台自动抓取全学期课表...", Toast.LENGTH_LONG).show()
                syncScheduleHeadless(force = true)
                return@evaluateJavascript
            }
            Toast.makeText(this, "正由 ${cfg.model}（低推理）划分全学期课表...", Toast.LENGTH_SHORT).show()
            thread {
                try {
                    val parsed = AiScheduleImporter.recognizeFromText(clean, cfg)
                    runOnUiThread {
                        if (parsed.isEmpty()) {
                            Toast.makeText(this, "AI 未识别出有效课程", Toast.LENGTH_SHORT).show()
                            return@runOnUiThread
                        }
                        ScheduleManager.saveCourses(this, parsed)
                        renderScheduleGrid()
                        renderTodayTab()
                        Toast.makeText(this, "AI 已划分并导入 ${parsed.size} 门全学期课程", Toast.LENGTH_LONG).show()
                        binding.bottomNav.selectedItemId = R.id.nav_schedule
                    }
                } catch (e: Exception) {
                    runOnUiThread { Toast.makeText(this, "AI 划分失败：${e.message}", Toast.LENGTH_LONG).show() }
                }
            }
        }
    }

    private fun showAiTextImportDialog() {
        val et = styledEditText(
            "请从教务系统复制整页课表文字粘贴到这里，AI 将自动展开 1-20 周全部课程",
            multiline = true
        )
        buildRoundedDialog("AI 文本课表导入（兼容 DeepSeek / GPT）", et, "开始整理导入") {
            val raw = et.text.toString().trim()
            if (raw.isEmpty()) return@buildRoundedDialog
            val cfg = AiScheduleImporter.getConfig(this)
            Toast.makeText(this, "正在调用 ${cfg.model}（低推理模式）整理课表...", Toast.LENGTH_SHORT).show()
            thread {
                try {
                    val parsed = AiScheduleImporter.recognizeFromText(raw, cfg)
                    runOnUiThread {
                        if (parsed.isEmpty()) {
                            Toast.makeText(this, "未整理出有效课程，请粘贴完整课表文本", Toast.LENGTH_LONG).show()
                            return@runOnUiThread
                        }
                        ScheduleManager.saveCourses(this, parsed)
                        renderScheduleGrid()
                        renderTodayTab()
                        if (CourseAlarmHelper.isEnabled(this)) {
                            binding.tvRemindStatus.text = CourseAlarmHelper.scheduleNextReminder(this)
                        }
                        Toast.makeText(this, "AI 整理成功！已导入 ${parsed.size} 门课程", Toast.LENGTH_LONG).show()
                        binding.bottomNav.selectedItemId = R.id.nav_schedule
                    }
                } catch (e: Exception) {
                    runOnUiThread { Toast.makeText(this, "导入失败：${e.message}", Toast.LENGTH_LONG).show() }
                }
            }
        }
    }

    private fun showAiConfigDialog(afterSavePickImage: Boolean) {
        val cur = AiScheduleImporter.getConfig(this)
        val density = resources.displayMetrics.density
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val tip = TextView(this).apply {
            text = "点击一键填充主流接口（推理等级已默认设为最低，响应更快）："
            textSize = 12f
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_sub))
        }
        val etBase = styledEditText("Base URL", cur.baseUrl)
        val etModel = styledEditText("模型名称 (如 deepseek-chat / gpt-4o-mini / qwen-vl-max)", cur.model)
        val etKey = styledEditText("API Key (sk-...)", cur.apiKey)
        val presetRow = GridLayout(this).apply {
            columnCount = 2
            setPadding(0, (8 * density).toInt(), 0, (8 * density).toInt())
        }
        AiScheduleImporter.PRESETS.forEach { preset ->
            val btn = TextView(this).apply {
                text = preset.label
                textSize = 11f
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_main))
                background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_pill)
                setPadding((8 * density).toInt(), (8 * density).toInt(), (8 * density).toInt(), (8 * density).toInt())
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins((4 * density).toInt(), (4 * density).toInt(), (4 * density).toInt(), (4 * density).toInt())
                }
                setOnClickListener {
                    etBase.setText(preset.baseUrl)
                    etModel.setText(preset.model)
                    Toast.makeText(this@MainActivity, "已填入 ${preset.label}", Toast.LENGTH_SHORT).show()
                }
            }
            presetRow.addView(btn)
        }
        wrap.addView(tip); wrap.addView(presetRow); wrap.addView(etBase); wrap.addView(etModel); wrap.addView(etKey)

        buildRoundedDialog("AI 课表接口配置（默认最低推理）", wrap, "保存") {
            AiScheduleImporter.saveConfig(
                this,
                etBase.text.toString(),
                etModel.text.toString(),
                etKey.text.toString()
            )
            Toast.makeText(this, "AI API 配置已保存", Toast.LENGTH_SHORT).show()
            if (afterSavePickImage) {
                pickScheduleImageLauncher.launch("image/*")
            }
        }
    }

    private fun importScheduleFromImageUri(uri: Uri) {
        val cfg = AiScheduleImporter.getConfig(this)
        Toast.makeText(this, "正在调用 AI 识别总课表图片，请稍候...", Toast.LENGTH_LONG).show()
        thread {
            try {
                val parsed = AiScheduleImporter.recognizeFromImageUri(this, uri, cfg)
                runOnUiThread {
                    if (parsed.isEmpty()) {
                        Toast.makeText(this, "未从图片识别出课程，请确保截全周课表网格", Toast.LENGTH_LONG).show()
                        return@runOnUiThread
                    }
                    ScheduleManager.saveCourses(this, parsed)
                    renderScheduleGrid()
                    renderTodayTab()
                    if (CourseAlarmHelper.isEnabled(this)) {
                        binding.tvRemindStatus.text = CourseAlarmHelper.scheduleNextReminder(this)
                    }
                    Toast.makeText(this, "AI 识别成功！已导入 ${parsed.size} 门课程", Toast.LENGTH_LONG).show()
                    binding.bottomNav.selectedItemId = R.id.nav_schedule
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "AI 识别失败：${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    // ==================== 今日与动态课表 UI ====================

    private fun setupTodayAndSchedule() {
        binding.tvTodayHeroRight.setOnClickListener { binding.bottomNav.selectedItemId = R.id.nav_schedule }
        binding.quickMorningRun.setOnClickListener {
            openMorningRunNativePage(autoSync = false)
        }
        binding.quickElecPay.setOnClickListener {
            openElecNativePage()
        }
        binding.quickExamInfo.setOnClickListener {
            openEduNativePage(autoSyncKind = "考试安排")
        }

        binding.tvWeekTitle.setOnClickListener { showWeekPickerDialog() }
        binding.btnPrevWeek.setOnClickListener {
            val targetW = if (currentWeek <= 0) ScheduleManager.MAX_WEEK else (currentWeek - 1).coerceAtLeast(1)
            animateWeekSwitch(targetW, direction = -1)
        }
        binding.btnNextWeek.setOnClickListener {
            val targetW = if (currentWeek <= 0) 1 else (currentWeek + 1).coerceAtMost(ScheduleManager.MAX_WEEK)
            animateWeekSwitch(targetW, direction = 1)
        }
        binding.btnAddCourse.setOnClickListener { showAddCourseDialog() }
        binding.btnRefreshTodayExam.setOnClickListener { syncEduCenterHeadless(targetKind = "考试安排", force = true) }
        binding.btnTodayExamDetail.setOnClickListener { openEduNativePage(autoSyncKind = "考试安排") }
        binding.btnTodayPickupDetail.setOnClickListener { openPickupNativePage() }
    }

    private fun animateWeekSwitch(targetWeek: Int, direction: Int) {
        if (targetWeek == currentWeek) {
            binding.scheduleGridContainer.animate().translationX(0f).alpha(1f).setDuration(160).start()
            return
        }
        val grid = binding.scheduleGridContainer
        val slideOffset = 90f * resources.displayMetrics.density * direction
        grid.animate().cancel()
        currentWeek = targetWeek
        updateWeekTitleAndGrid()
        grid.translationX = slideOffset
        grid.alpha = 0.25f
        grid.animate()
            .translationX(0f)
            .alpha(1f)
            .setDuration(220)
            .setInterpolator(android.view.animation.DecelerateInterpolator())
            .start()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (currentTab == R.id.nav_schedule && binding.layoutSchedule.visibility == View.VISIBLE) {
            val navTop = binding.bottomNav.top
            val grid = binding.scheduleGridContainer
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    schedSwipeDownX = ev.rawX
                    schedSwipeDownY = ev.rawY
                    schedSwiped = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!schedSwiped && schedSwipeDownY < navTop) {
                        val dx = ev.rawX - schedSwipeDownX
                        val dy = ev.rawY - schedSwipeDownY
                        val dragStart = 12f * resources.displayMetrics.density
                        if (kotlin.math.abs(dx) > dragStart && kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.25f) {
                            grid.translationX = (dx * 0.45f).coerceIn(-160f * resources.displayMetrics.density, 160f * resources.displayMetrics.density)
                            grid.alpha = (1f - kotlin.math.abs(dx) / 1400f).coerceIn(0.45f, 1f)
                        }
                        val thresh = 68f * resources.displayMetrics.density
                        if (kotlin.math.abs(dx) > thresh && kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.35f) {
                            schedSwiped = true
                            if (dx < 0) {
                                val nextW = if (currentWeek <= 0) 1 else (currentWeek + 1).coerceAtMost(ScheduleManager.MAX_WEEK)
                                animateWeekSwitch(nextW, direction = 1)
                            } else {
                                val prevW = if (currentWeek <= 0) ScheduleManager.MAX_WEEK else (currentWeek - 1).coerceAtLeast(1)
                                animateWeekSwitch(prevW, direction = -1)
                            }
                            val cancelEv = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                            super.dispatchTouchEvent(cancelEv)
                            cancelEv.recycle()
                            return true
                        }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!schedSwiped && (grid.translationX != 0f || grid.alpha < 1f)) {
                        grid.animate().translationX(0f).alpha(1f).setDuration(180).start()
                    }
                }
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun renderTodayTab() {
        val cal = Calendar.getInstance()
        val dow = when (cal.get(Calendar.DAY_OF_WEEK)) {
            Calendar.MONDAY -> 1
            Calendar.TUESDAY -> 2
            Calendar.WEDNESDAY -> 3
            Calendar.THURSDAY -> 4
            Calendar.FRIDAY -> 5
            Calendar.SATURDAY -> 6
            else -> 7
        }
        val realWeek = ScheduleManager.getCurrentRealWeek(this)
        val all = ScheduleManager.getCoursesForWeek(this, realWeek)
        val todayCourses = all.filter { it.dayOfWeek == dow }.sortedBy { it.startSlot }
        binding.tvTodayCount.text = "共 ${todayCourses.size} 节课"

        if (todayCourses.isNotEmpty()) {
            val first = todayCourses.first()
            binding.tvNextCourseTitle.text = first.name
            val tInfo = if (first.teacher.isNotEmpty()) " · ${first.teacher}" else ""
            binding.tvNextCourseMeta.text = "${ScheduleManager.slotTimeRange(first.startSlot)} · ${first.room}$tInfo"
        } else if (ScheduleManager.getCourses(this).isEmpty()) {
            binding.tvNextCourseTitle.text = "尚未同步个人课表"
            binding.tvNextCourseMeta.text = "在官网进入教务系统后将自动同步 1-19 周全部课表"
        } else {
            binding.tvNextCourseTitle.text = "今日暂无课程"
            binding.tvNextCourseMeta.text = "第${realWeek}周今日无排课 · 可去跑个阳光晨跑"
        }

        val density = resources.displayMetrics.density
        binding.listTodayCourses.removeAllViews()
        if (todayCourses.isEmpty()) {
            binding.listTodayCourses.addView(TextView(this).apply {
                text = if (ScheduleManager.getCourses(this@MainActivity).isEmpty())
                    "当前暂无课表数据，点击「校园 -> 教务查课表」登录进入教学一体化服务平台即可自动导入"
                else "今天没有排课"
                textSize = 12f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_sub))
                setPadding(0, (6 * density).toInt(), 0, (6 * density).toInt())
            })
        } else {
            todayCourses.forEach { c ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = GradientDrawable().apply {
                        setColor(ContextCompat.getColor(this@MainActivity, R.color.card_bg))
                        cornerRadius = 14f * density
                        setStroke((1 * density).toInt(), ContextCompat.getColor(this@MainActivity, R.color.card_stroke))
                    }
                    val p = (12 * density).toInt()
                    setPadding(p, p, p, p)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = (8 * density).toInt() }
                }
                val bar = View(this).apply {
                    layoutParams = LinearLayout.LayoutParams((4 * density).toInt(), (34 * density).toInt()).apply {
                        marginEnd = (10 * density).toInt()
                    }
                    background = GradientDrawable().apply {
                        setColor(Color.parseColor(c.colorHex))
                        cornerRadius = 2f * density
                    }
                }
                val col = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    addView(TextView(this@MainActivity).apply {
                        text = c.name
                        textSize = 14f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_main))
                    })
                    val locTeacher = listOf(ScheduleManager.slotTimeRange(c.startSlot), c.room, c.teacher)
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                    addView(TextView(this@MainActivity).apply {
                        text = locTeacher
                        textSize = 11f
                        setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_sub))
                    })
                }
                row.addView(bar)
                row.addView(col)
                binding.listTodayCourses.addView(row)
            }
        }

        renderTodayExamSection(density)
        renderTodayPickupSection(density)
    }

    private fun updateWeekTitleAndGrid() {
        binding.tvWeekTitle.text = if (currentWeek == 0) "学期总表 ▾" else "第 $currentWeek 周 ▾"
        setupGreetingHeader()
        renderScheduleGrid()
    }

    private fun showWeekPickerDialog() {
        val density = resources.displayMetrics.density
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val primary = AppThemePalette.fromId(prefs.getString("themeId", AppThemePalette.SKY_BLUE.id)).primaryColor

        val btnAll = TextView(this).apply {
            text = "查看学期总课表（1-${ScheduleManager.MAX_WEEK}周全部课程）"
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding((14 * density).toInt(), (11 * density).toInt(), (14 * density).toInt(), (11 * density).toInt())
            if (currentWeek == 0) {
                setTextColor(Color.WHITE)
                background = GradientDrawable().apply { setColor(primary); cornerRadius = 14f * density }
            } else {
                setTextColor(primary)
                background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_pill)
            }
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = (10 * density).toInt()
            }
        }
        wrap.addView(btnAll)

        val grid = GridLayout(this).apply { columnCount = 4 }
        val weekButtons = mutableListOf<Pair<Int, TextView>>()
        for (w in 1..ScheduleManager.MAX_WEEK) {
            val isCur = w == currentWeek
            val b = TextView(this).apply {
                text = "第${w}周"
                textSize = 12.5f
                gravity = Gravity.CENTER
                if (isCur) {
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.WHITE)
                    background = GradientDrawable().apply { setColor(primary); cornerRadius = 12f * density }
                } else {
                    setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_main))
                    background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_pill)
                }
                setPadding(0, (9 * density).toInt(), 0, (9 * density).toInt())
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins((3 * density).toInt(), (3 * density).toInt(), (3 * density).toInt(), (3 * density).toInt())
                }
            }
            weekButtons.add(w to b)
            grid.addView(b)
        }
        wrap.addView(grid)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * density).toInt(), (20 * density).toInt(), (20 * density).toInt(), (16 * density).toInt())
            background = GradientDrawable().apply {
                setColor(ContextCompat.getColor(this@MainActivity, R.color.card_bg))
                setStroke((1 * density).toInt(), ContextCompat.getColor(this@MainActivity, R.color.card_stroke))
                cornerRadius = 22f * density
            }
        }
        card.addView(TextView(this).apply {
            text = "选择课表周次或总览"
            textSize = 17f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_main))
            setPadding(0, 0, 0, (12 * density).toInt())
        })
        card.addView(wrap)
        val btnClose = TextView(this).apply {
            text = "关闭"
            textSize = 13f
            gravity = Gravity.CENTER
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_pill)
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_sub))
            setPadding((18 * density).toInt(), (10 * density).toInt(), (18 * density).toInt(), (10 * density).toInt())
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.END
                topMargin = (10 * density).toInt()
            }
        }
        card.addView(btnClose)
        val dlg = AlertDialog.Builder(this).setView(card).create()
        dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)
        btnClose.setOnClickListener { dlg.dismiss() }
        btnAll.setOnClickListener {
            currentWeek = 0
            updateWeekTitleAndGrid()
            dlg.dismiss()
        }
        weekButtons.forEach { (w, view) ->
            view.setOnClickListener {
                currentWeek = w
                updateWeekTitleAndGrid()
                dlg.dismiss()
            }
        }
        dlg.show()
    }

    private fun renderScheduleGrid() {
        val density = resources.displayMetrics.density
        val allCourses = ScheduleManager.getCourses(this)
        val courses = if (currentWeek == 0) allCourses else ScheduleManager.getCoursesForWeek(this, currentWeek)
        val hasWeekend = allCourses.any { it.dayOfWeek >= 6 }
        val maxDay = if (hasWeekend) 7 else 5

        val container = binding.scheduleGridContainer
        container.removeAllViews()

        val dayNames = listOf("一", "二", "三", "四", "五", "六", "日")
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        header.addView(TextView(this).apply {
            text = if (currentWeek == 0) "总课表" else "第${currentWeek}周"
            gravity = Gravity.CENTER
            textSize = 11f
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_sub))
            layoutParams = LinearLayout.LayoutParams(0, (30 * density).toInt(), 0.85f)
        })
        for (d in 1..maxDay) {
            header.addView(TextView(this).apply {
                text = "周${dayNames[d - 1]}"
                gravity = Gravity.CENTER
                textSize = 11f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_sub))
                layoutParams = LinearLayout.LayoutParams(0, (30 * density).toInt(), 1f)
            })
        }
        container.addView(header)

        // 严格对齐学校教务第1列真实作息时间
        val slotLabels = listOf(
            "1\n08:00\n09:40",
            "2\n10:00\n11:40",
            "3\n14:00\n15:40",
            "4\n16:00\n18:35",
            "5\n19:00\n21:35"
        )
        for (slot in 1..5) {
            if (slot == 3 || slot == 5) {
                container.addView(TextView(this).apply {
                    text = if (slot == 3) "— 午休 —" else "— 晚休 —"
                    gravity = Gravity.CENTER
                    textSize = 10f
                    setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_sub))
                    setPadding(0, (3 * density).toInt(), 0, (3 * density).toInt())
                })
            }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    (92 * density).toInt()
                ).apply { bottomMargin = (4 * density).toInt() }
            }
            row.addView(TextView(this).apply {
                text = slotLabels[slot - 1]
                gravity = Gravity.CENTER
                textSize = 9.5f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_sub))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.85f)
            })
            for (day in 1..maxDay) {
                val item = courses.firstOrNull { it.dayOfWeek == day && it.startSlot == slot }
                val isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
                if (item != null) {
                    val baseColor = Color.parseColor(item.colorHex)
                    val cellBox = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.TOP
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                            setMargins((2 * density).toInt(), 0, (2 * density).toInt(), 0)
                        }
                        setPadding((5 * density).toInt(), (5 * density).toInt(), (5 * density).toInt(), (5 * density).toInt())
                        // 透明柔色背景 + 细描边（对标 NewClass 风格）
                        background = GradientDrawable().apply {
                            setColor(ColorUtils.setAlphaComponent(baseColor, if (isDark) 58 else 36))
                            setStroke((1 * density).toInt(), ColorUtils.setAlphaComponent(baseColor, if (isDark) 115 else 72))
                            cornerRadius = 10f * density
                        }
                        setOnClickListener {
                            showRoundedMessageDialog(
                                title = item.name,
                                message = "时间：${ScheduleManager.slotTimeRange(item.startSlot)}\n" +
                                    "地点：${item.room.ifEmpty { "未填写" }}\n" +
                                    "教师：${item.teacher.ifEmpty { "未填写" }}\n" +
                                    "周次：${item.weekLabel}\n\n（长按此课程方块可快速删除）",
                                posText = "知道了",
                                negText = null
                            )
                        }
                        val slotCoursesAtCell = courses.filter { it.dayOfWeek == day && it.startSlot == slot }
                        setOnLongClickListener {
                            confirmDeleteCourseFromCell(slotCoursesAtCell.ifEmpty { listOf(item) })
                            true
                        }
                    }
                    // 顶部彩色细指示条
                    cellBox.addView(View(this).apply {
                        layoutParams = LinearLayout.LayoutParams((16 * density).toInt(), (3 * density).toInt()).apply {
                            bottomMargin = (3 * density).toInt()
                        }
                        background = GradientDrawable().apply {
                            setColor(baseColor)
                            cornerRadius = 1.5f * density
                        }
                    })
                    // 课程名称：深色（高对比）
                    cellBox.addView(TextView(this).apply {
                        text = item.name
                        textSize = if (hasWeekend) 8.5f else 9.5f
                        setTypeface(null, Typeface.BOLD)
                        maxLines = 3
                        ellipsize = TextUtils.TruncateAt.END
                        setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_main))
                    })
                    // 地点：浅色
                    if (item.room.isNotEmpty()) {
                        cellBox.addView(TextView(this).apply {
                            text = item.room
                            textSize = if (hasWeekend) 7.5f else 8.5f
                            maxLines = 2
                            ellipsize = TextUtils.TruncateAt.END
                            setPadding(0, (2 * density).toInt(), 0, 0)
                            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_sub))
                        })
                    }
                    // 老师：更浅色
                    if (item.teacher.isNotEmpty()) {
                        cellBox.addView(TextView(this).apply {
                            text = item.teacher
                            textSize = 7.5f
                            maxLines = 1
                            ellipsize = TextUtils.TruncateAt.END
                            setTextColor(ColorUtils.setAlphaComponent(ContextCompat.getColor(this@MainActivity, R.color.text_sub), 190))
                        })
                    }
                    if (currentWeek == 0) {
                        val slotCourses = courses.filter { it.dayOfWeek == day && it.startSlot == slot }
                        val wkTip = if (slotCourses.size > 1) "${item.weekLabel} (+${slotCourses.size - 1}门)" else item.weekLabel
                        cellBox.addView(TextView(this).apply {
                            text = wkTip
                            textSize = 7f
                            maxLines = 1
                            ellipsize = TextUtils.TruncateAt.END
                            setTextColor(baseColor)
                        })
                        if (slotCourses.size > 1) {
                            cellBox.setOnClickListener {
                                val detailMsg = slotCourses.joinToString("\n\n") { sc ->
                                    "【${sc.name}】\n时间：${ScheduleManager.slotTimeRange(sc.startSlot)}\n地点：${sc.room.ifEmpty { "未填写" }}\n教师：${sc.teacher.ifEmpty { "未填写" }}\n周次：${sc.weekLabel}"
                                }
                                showRoundedMessageDialog("该时段共 ${slotCourses.size} 门排课（长按可删）", detailMsg, "知道了", null)
                            }
                            cellBox.setOnLongClickListener {
                                confirmDeleteCourseFromCell(slotCourses)
                                true
                            }
                        }
                    }
                    row.addView(cellBox)
                } else {
                    val emptyCell = View(this).apply {
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                            setMargins((2 * density).toInt(), 0, (2 * density).toInt(), 0)
                        }
                        background = GradientDrawable().apply {
                            setColor(ColorUtils.setAlphaComponent(ContextCompat.getColor(this@MainActivity, R.color.card_bg), 175))
                            cornerRadius = 10f * density
                            setStroke((1 * density).toInt(), ContextCompat.getColor(this@MainActivity, R.color.card_stroke))
                        }
                    }
                    row.addView(emptyCell)
                }
            }
            container.addView(row)
        }
    }

    private fun confirmDeleteCourseFromCell(candidates: List<ScheduleManager.CourseItem>) {
        if (candidates.isEmpty()) return
        if (candidates.size == 1) {
            val c = candidates.first()
            showRoundedMessageDialog(
                title = "删除课程",
                message = "确定要从课表中删除「${c.name}」吗？\n时间：${ScheduleManager.slotTimeRange(c.startSlot)}\n周次：${c.weekLabel}",
                posText = "删除",
                negText = "取消"
            ) {
                ScheduleManager.deleteCourse(this, c)
                renderScheduleGrid()
                renderTodayTab()
                if (CourseAlarmHelper.isEnabled(this)) {
                    binding.tvRemindStatus.text = CourseAlarmHelper.scheduleNextReminder(this)
                }
                Toast.makeText(this, "已删除「${c.name}」", Toast.LENGTH_SHORT).show()
            }
        } else {
            val labels = candidates.map { "${it.name} (${it.weekLabel} · ${it.room.ifEmpty { "无教室" }})" }.toTypedArray()
            showRoundedChoiceDialog("长按删除哪门课程？", labels) { which ->
                val target = candidates[which]
                ScheduleManager.deleteCourse(this, target)
                renderScheduleGrid()
                renderTodayTab()
                if (CourseAlarmHelper.isEnabled(this)) {
                    binding.tvRemindStatus.text = CourseAlarmHelper.scheduleNextReminder(this)
                }
                Toast.makeText(this, "已删除「${target.name}」", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun showAddCourseDialog() {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val etName = styledEditText("课程名称 (如 概率论)")
        val etRoom = styledEditText("教室 (如 22109)")
        val etTeacher = styledEditText("教师姓名 (可选)")
        val etWeeks = styledEditText("周次 (如 1-19周 或 1-15单周)", "1-19周")
        val spDay = styledSpinner(listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日"))
        val spSlot = styledSpinner(listOf("1 (08:00-09:40)", "2 (10:00-11:40)", "3 (14:00-15:40)", "4 (16:00-18:35)", "5 (19:00-21:35)"))
        wrap.addView(etName); wrap.addView(etRoom); wrap.addView(etTeacher); wrap.addView(etWeeks); wrap.addView(spDay); wrap.addView(spSlot)

        buildRoundedDialog("添加课程", wrap, "保存") {
            val name = etName.text.toString().trim()
            if (name.isNotEmpty()) {
                ScheduleManager.addCourse(
                    this,
                    name,
                    etRoom.text.toString().trim(),
                    etTeacher.text.toString().trim(),
                    spDay.selectedItemPosition + 1,
                    spSlot.selectedItemPosition + 1,
                    etWeeks.text.toString().trim()
                )
                renderScheduleGrid()
                renderTodayTab()
            }
        }
    }

    private fun buildRoundedDialog(
        title: String,
        body: View,
        posText: String?,
        negText: String? = "取消",
        onCancel: (() -> Unit)? = null,
        wrapScroll: Boolean = true,
        onPositive: (() -> Unit)? = null
    ): AlertDialog {
        val density = resources.displayMetrics.density
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * density).toInt(), (20 * density).toInt(), (20 * density).toInt(), (16 * density).toInt())
            background = GradientDrawable().apply {
                setColor(ContextCompat.getColor(this@MainActivity, R.color.card_bg))
                setStroke((1 * density).toInt(), ContextCompat.getColor(this@MainActivity, R.color.card_stroke))
                cornerRadius = 22f * density
            }
        }
        if (title.isNotEmpty()) {
            card.addView(TextView(this).apply {
                text = title
                textSize = 17f
                setTypeface(null, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_main))
                setPadding(0, 0, 0, (12 * density).toInt())
            })
        }
        if (wrapScroll) {
            val sv = android.widget.ScrollView(this).apply {
                overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
                isVerticalScrollBarEnabled = false
                addView(body)
            }
            card.addView(sv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        } else {
            card.addView(body)
        }
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, (16 * density).toInt(), 0, 0)
        }
        val dlg = AlertDialog.Builder(this).setView(card).create()
        dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)
        if (onCancel != null) {
            dlg.setOnCancelListener { onCancel() }
        }

        if (negText != null) {
            val btnCancel = TextView(this).apply {
                text = negText
                textSize = 13f
                gravity = Gravity.CENTER
                background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_pill)
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_sub))
                setPadding((18 * density).toInt(), (10 * density).toInt(), (18 * density).toInt(), (10 * density).toInt())
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    if (posText != null) marginEnd = (10 * density).toInt()
                }
                setOnClickListener {
                    onCancel?.invoke()
                    dlg.dismiss()
                }
            }
            btnRow.addView(btnCancel)
        }
        if (posText != null) {
            val primary = AppThemePalette.fromId(prefs.getString("themeId", AppThemePalette.SKY_BLUE.id)).primaryColor
            val btnOk = TextView(this).apply {
                text = posText
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                background = GradientDrawable().apply {
                    setColor(primary)
                    cornerRadius = 14f * density
                }
                setPadding((20 * density).toInt(), (10 * density).toInt(), (20 * density).toInt(), (10 * density).toInt())
                setOnClickListener {
                    onPositive?.invoke()
                    dlg.dismiss()
                }
            }
            btnRow.addView(btnOk)
        }
        card.addView(btnRow)
        dlg.show()
        return dlg
    }

    private fun showRoundedMessageDialog(
        title: String,
        message: String,
        posText: String = "知道了",
        negText: String? = null,
        onCancel: (() -> Unit)? = null,
        onPositive: (() -> Unit)? = null
    ) {
        val tv = TextView(this).apply {
            text = message
            textSize = 14.5f
            setLineSpacing(6f, 1.2f)
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_sub))
        }
        buildRoundedDialog(title, tv, posText, negText, onCancel, wrapScroll = true, onPositive = onPositive)
    }

    private fun showRoundedChoiceDialog(title: String, options: Array<String>, onSelect: (Int) -> Unit) {
        val density = resources.displayMetrics.density
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * density).toInt(), (20 * density).toInt(), (20 * density).toInt(), (16 * density).toInt())
            background = GradientDrawable().apply {
                setColor(ContextCompat.getColor(this@MainActivity, R.color.card_bg))
                setStroke((1 * density).toInt(), ContextCompat.getColor(this@MainActivity, R.color.card_stroke))
                cornerRadius = 22f * density
            }
        }
        card.addView(TextView(this).apply {
            text = title
            textSize = 17f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_main))
            setPadding(0, 0, 0, (12 * density).toInt())
        })
        val dlg = AlertDialog.Builder(this).setView(card).create()
        dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)
        val listWrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        options.forEachIndexed { index, label ->
            val row = TextView(this).apply {
                text = label
                textSize = 13.5f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_main))
                background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_pill)
                setPadding((14 * density).toInt(), (12 * density).toInt(), (14 * density).toInt(), (12 * density).toInt())
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = (8 * density).toInt()
                }
                setOnClickListener {
                    dlg.dismiss()
                    onSelect(index)
                }
            }
            listWrap.addView(row)
        }
        card.addView(android.widget.ScrollView(this).apply {
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            isVerticalScrollBarEnabled = false
            addView(listWrap)
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val btnCancel = TextView(this).apply {
            text = "取消"
            textSize = 13f
            gravity = Gravity.CENTER
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_pill)
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_sub))
            setPadding((18 * density).toInt(), (10 * density).toInt(), (18 * density).toInt(), (10 * density).toInt())
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.END
                topMargin = (8 * density).toInt()
            }
            setOnClickListener { dlg.dismiss() }
        }
        card.addView(btnCancel)
        dlg.show()
    }

    private fun styledEditText(
        hintText: String,
        initialText: String = "",
        isPassword: Boolean = false,
        isNumber: Boolean = false,
        multiline: Boolean = false
    ): EditText {
        val density = resources.displayMetrics.density
        return EditText(this).apply {
            hint = hintText
            if (initialText.isNotEmpty()) setText(initialText)
            if (isPassword) {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            } else if (isNumber) {
                inputType = InputType.TYPE_CLASS_NUMBER
            }
            if (multiline) {
                minLines = 5
                maxLines = 10
                gravity = Gravity.TOP or Gravity.START
            }
            textSize = 14f
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_main))
            setHintTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_sub))
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_pill)
            val pH = (14 * density).toInt()
            val pV = (12 * density).toInt()
            setPadding(pH, pV, pH, pV)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = (8 * density).toInt()
            }
        }
    }

    private fun styledSpinner(items: List<String>, selectedIndex: Int = 0): Spinner {
        val density = resources.displayMetrics.density
        return Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, items)
            setSelection(selectedIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0)))
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_pill)
            setPadding((10 * density).toInt(), (4 * density).toInt(), (10 * density).toInt(), (4 * density).toInt())
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = (8 * density).toInt()
            }
        }
    }

    private data class ExamNoticeItem(
        val title: String,
        val detail: String,
        val isQuiz: Boolean
    )

    private fun parseExamNotifications(rawText: String): List<ExamNoticeItem> {
        if (rawText.isBlank()) return emptyList()
        val items = mutableListOf<ExamNoticeItem>()
        var inQuiz = false
        val ignoreMarkers = listOf("暂未公布", "未查询到", "没有查询到", "正在查询", "尚未拉取", "查询超时", "未检测到")
        val skipFieldValues = setOf("正常考试", "期初考试", "期中考试", "期末考试", "正常", "补考", "重修", "期初", "期中", "期末")
        rawText.lines().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEach
            if (line.contains("【考试安排查询】")) {
                inQuiz = false
                return@forEach
            }
            if (line.contains("【随堂考试查询】")) {
                inQuiz = true
                return@forEach
            }
            if (ignoreMarkers.any { line.contains(it) }) return@forEach
            if (line.startsWith("序号") || line.contains("课程名称")) return@forEach

            val tokens = if (line.contains(" · ")) {
                line.split(" · ").map { it.trim() }.filter { it.isNotEmpty() }
            } else {
                line.split(Regex("\\s{2,}|\\t|\\s+")).map { it.trim() }.filter { it.isNotEmpty() }
            }.dropWhile { it.all { ch -> ch.isDigit() } }

            if (tokens.isEmpty()) return@forEach
            val courseIdx = tokens.indexOfFirst { tok ->
                tok.any { it.code in 0x4E00..0x9FFF } &&
                    !tok.contains("校区") &&
                    tok !in skipFieldValues &&
                    !Regex("""^\d{4}-\d{4}-[12]$""").matches(tok)
            }
            val title = if (courseIdx >= 0) tokens[courseIdx] else tokens.first()
            val detailParts = tokens.filterIndexed { idx, _ -> idx != if (courseIdx >= 0) courseIdx else 0 }
            val detail = detailParts.joinToString(" · ").ifEmpty { "点击查看考场与座位详情" }
            items.add(ExamNoticeItem(title = title, detail = detail, isQuiz = inQuiz))
        }
        return items
    }

    private fun buildTodayNoticeCard(
        density: Float,
        accentColor: Int,
        title: String,
        subtitle: String,
        badgeText: String,
        onClick: () -> Unit
    ): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                setColor(ContextCompat.getColor(this@MainActivity, R.color.card_bg))
                cornerRadius = 14f * density
                setStroke((1 * density).toInt(), ContextCompat.getColor(this@MainActivity, R.color.card_stroke))
            }
            val p = (12 * density).toInt()
            setPadding(p, p, p, p)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * density).toInt() }
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
        val bar = View(this).apply {
            layoutParams = LinearLayout.LayoutParams((4 * density).toInt(), (32 * density).toInt()).apply {
                marginEnd = (10 * density).toInt()
            }
            background = GradientDrawable().apply {
                setColor(accentColor)
                cornerRadius = 2f * density
            }
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(this@MainActivity).apply {
                text = title
                textSize = 13.5f
                setTypeface(null, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_main))
            })
            addView(TextView(this@MainActivity).apply {
                text = subtitle
                textSize = 11f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_sub))
            })
        }
        val badge = TextView(this).apply {
            text = badgeText
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setTextColor(accentColor)
            setPadding((8 * density).toInt(), (4 * density).toInt(), 0, (4 * density).toInt())
        }
        row.addView(bar)
        row.addView(col)
        row.addView(badge)
        return row
    }

    private fun renderTodayExamSection(density: Float) {
        val rawExam = prefs.getString("edu_exams_text", "").orEmpty()
        val exams = parseExamNotifications(rawExam)
        binding.listTodayExams.removeAllViews()
        when {
            rawExam.isBlank() -> {
                binding.listTodayExams.addView(
                    buildTodayNoticeCard(
                        density = density,
                        accentColor = ContextCompat.getColor(this, R.color.primary),
                        title = "尚未同步考试安排",
                        subtitle = "来自教务系统「考试安排查询」，点击立即同步",
                        badgeText = "同步 ›"
                    ) {
                        syncEduCenterHeadless(targetKind = "考试安排", force = true)
                    }
                )
            }
            exams.isEmpty() -> {
                binding.listTodayExams.addView(
                    buildTodayNoticeCard(
                        density = density,
                        accentColor = Color.parseColor("#64748B"),
                        title = "本学期暂未公布考试安排",
                        subtitle = "已连接教务「考试安排查询」，点击进入查看或刷新",
                        badgeText = "查看 ›"
                    ) {
                        openEduNativePage(autoSyncKind = "考试安排")
                    }
                )
            }
            else -> {
                exams.forEach { exam ->
                    val accent = if (exam.isQuiz) Color.parseColor("#F59E0B") else ContextCompat.getColor(this, R.color.primary)
                    val tag = if (exam.isQuiz) "随堂" else "考试"
                    binding.listTodayExams.addView(
                        buildTodayNoticeCard(
                            density = density,
                            accentColor = accent,
                            title = exam.title,
                            subtitle = exam.detail,
                            badgeText = "$tag ›"
                        ) {
                            openEduNativePage(autoSyncKind = "考试安排")
                        }
                    )
                }
            }
        }
    }

    private fun renderTodayPickupSection(density: Float) {
        binding.listTodayPickup.removeAllViews()
        val entries = listOf(
            Triple(PickupLauncherHelper.Destination.TAOBAO_PENDING, "淘宝待取快递通知", "查看 ›"),
            Triple(PickupLauncherHelper.Destination.PINDUODUO_PENDING, "拼多多待取快递通知", "查看 ›")
        )
        entries.forEach { (dest, title, actionText) ->
            binding.listTodayPickup.addView(
                buildTodayNoticeCard(
                    density = density,
                    accentColor = Color.parseColor(dest.accentHex),
                    title = title,
                    subtitle = dest.subtitle,
                    badgeText = actionText
                ) {
                    PickupLauncherHelper.open(this, dest)
                }
            )
        }
    }

    // ==================== 掌上电费会话同步、DOM 兜底与实时电量 ====================

    inner class CampusBridge {
        @JavascriptInterface
        fun onLoginError(msg: String) {
            runOnUiThread {
                if (campusLoginVerifying || elecAutoActive) {
                    notifyCampusPasswordError(msg)
                }
            }
        }

        @JavascriptInterface
        fun onLoginCredentials(user: String, pass: String) {
            if (user.isBlank() || pass.isBlank()) return
            runOnUiThread {
                val cur = AccountManager.getActiveAccount(this@MainActivity)
                val updated = AccountManager.SavedAccount(
                    id = cur?.id ?: "acc_${System.currentTimeMillis()}",
                    label = cur?.label?.ifBlank { user } ?: user,
                    portalUser = cur?.portalUser ?: "",
                    portalPass = cur?.portalPass ?: "",
                    campusUser = user,
                    campusPass = pass
                )
                AccountManager.saveOrUpdateAccount(this@MainActivity, updated)
                renderSavedAccounts()
            }
        }

        @JavascriptInterface
        fun onRechargeApiCaptured(url: String, reqBody: String, respBody: String) {
            runOnUiThread {
                try {
                    if (reqBody.contains("rechMerMapId")) {
                        val req = JSONObject(reqBody)
                        val rid = req.optString("rechMerMapId")
                        val cno = req.optString("custRechNo")
                        if (rid.isNotEmpty()) {
                            prefs.edit().putString("saved_rechMerMapId", rid).apply()
                        }
                        if (cno.isNotEmpty() && binding.etAccountNo.text.isNullOrBlank()) {
                            prefs.edit().putString("saved_accountNo", cno).apply()
                            binding.etAccountNo.setText(cno)
                        }
                    }
                    if (url.contains("selectAndCheckOrder") || url.contains("toShowPayRecharge")) {
                        if (respBody.startsWith("{")) {
                            val resp = JSONObject(respBody)
                            val dataObj = resp.optJSONObject("datajson")
                                ?: resp.optJSONObject("data_json")
                                ?: resp.optJSONObject("data")
                                ?: resp
                            val devArr = dataObj.optJSONArray("deviceInfo")
                            if (devArr != null && devArr.length() > 0) {
                                lastDeviceInfo = devArr.optJSONObject(0)
                                var power = lastDeviceInfo?.optString("unitValue", "").orEmpty()
                                var bal = ""
                                val infos = lastDeviceInfo?.optJSONArray("infos")
                                if (infos != null) {
                                    for (i in 0 until infos.length()) {
                                        val o = infos.optJSONObject(i) ?: continue
                                        val k = o.optString("keyName")
                                        val v = o.optString("keyValue")
                                        if (k.contains("电量") && power.isEmpty()) power = v
                                        if (k.contains("余额")) bal = v
                                    }
                                }
                                if (power.isNotEmpty()) {
                                    prefs.edit().putString("saved_power", power).putString("saved_balance", bal).apply()
                                    refreshSessionStatusUi()
                                    if (elecAutoActive && !elecAutoPay) {
                                        elecAutoActive = false
                                        binding.tvElecMatchedTip.text = "电量已同步：$power（余额 $bal）"
                                        Toast.makeText(this@MainActivity, "电量已刷新：$power", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        }
                    }
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun injectCampusSessionHook() {
        val hookJs = """
            (function(){
              if (window.__hygxyHooked) return;
              window.__hygxyHooked = true;
              var origSetHeader = XMLHttpRequest.prototype.setRequestHeader;
              XMLHttpRequest.prototype.setRequestHeader = function(k, v) {
                if (k && k.toLowerCase() === 'sessiontoken' && v) {
                  window.__hygxySessionToken = v;
                }
                return origSetHeader.apply(this, arguments);
              };
              var origOpen = XMLHttpRequest.prototype.open;
              XMLHttpRequest.prototype.open = function(method, url) {
                this.__hygxyUrl = url || '';
                return origOpen.apply(this, arguments);
              };
              var origSend = XMLHttpRequest.prototype.send;
              XMLHttpRequest.prototype.send = function(body) {
                var self = this;
                var bodyStr = (typeof body === 'string') ? body : '';
                try {
                  if (bodyStr.indexOf('rechMerMapId') !== -1) {
                    var obj = JSON.parse(bodyStr);
                    if (obj.rechMerMapId) window.__hygxyLastRechId = String(obj.rechMerMapId);
                    if (obj.custRechNo) window.__hygxyLastCustNo = String(obj.custRechNo);
                  }
                } catch (e) {}
                this.addEventListener('load', function(){
                  try {
                    var u = self.__hygxyUrl || '';
                    var respTxt = self.responseText || '';
                    if (u && (u.indexOf('selectAndCheckOrder') !== -1 || u.indexOf('toShowPayRecharge') !== -1 || u.indexOf('typeList') !== -1 || u.indexOf('merMapList') !== -1 || u.indexOf('createPage') !== -1)) {
                      HygxyCampusBridge.onRechargeApiCaptured(u, bodyStr, respTxt);
                    }
                    if (respTxt && respTxt.charAt(0) === '{') {
                      var rJson = JSON.parse(respTxt);
                      var rMsg = String(rJson.message || rJson.msg || rJson.errorMsg || '');
                      var isLoginApi = /login|sso|auth|token/i.test(u) || /密码|账号|用户名|手机号/.test(rMsg);
                      if (isLoginApi && (rJson.type === 'E' || (rJson.code && String(rJson.code) !== '30300000' && String(rJson.code) !== '0' && String(rJson.code) !== '200')) && /密码|错误|账号|不存在|锁定|不正确|失败/.test(rMsg)) {
                        HygxyCampusBridge.onLoginError(rMsg);
                      }
                    }
                  } catch (e) {}
                });
                return origSend.apply(this, arguments);
              };
            })();
        """.trimIndent()
        binding.webCampus.evaluateJavascript(hookJs, null)
    }

    private fun extractCampusDomPowerFallback() {
        val js = """
            (function(){
              var txt = (document.body && document.body.innerText) || '';
              var pm = txt.match(/剩余电量[^\d]*([\d.]+\s*度)/);
              var bm = txt.match(/当前余额[^\d]*([\d.]+\s*元)/);
              var rm = txt.match(/公寓信息[^\d]*(\d{3,6})/);
              if (!pm && !bm) return null;
              return { power: pm ? pm[1] : '', balance: bm ? bm[1] : '', room: rm ? rm[1] : '' };
            })();
        """.trimIndent()
        binding.webCampus.evaluateJavascript(js) { raw ->
            if (raw.isNullOrBlank() || raw == "null") return@evaluateJavascript
            try {
                val o = JSONObject(raw)
                val p = o.optString("power")
                val b = o.optString("balance")
                val r = o.optString("room")
                if (p.isNotEmpty()) {
                    val ed = prefs.edit().putString("saved_power", p).putString("saved_balance", b)
                    if (r.isNotEmpty()) ed.putString("saved_accountNo", r)
                    ed.apply()
                    refreshSessionStatusUi()
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun syncCampusLocalStorage() {
        val js = """
            (function(){
              return {
                siteInfo: sessionStorage.getItem('siteInfo') || localStorage.getItem('siteInfo') || '',
                userBaseInfo: sessionStorage.getItem('userBaseInfo') || localStorage.getItem('userBaseInfo') || '',
                loginData: sessionStorage.getItem('loginData') || localStorage.getItem('loginData') || '',
                hookToken: window.__hygxySessionToken || '',
                lastRechId: window.__hygxyLastRechId || '',
                lastCustNo: window.__hygxyLastCustNo || ''
              };
            })();
        """.trimIndent()
        val liveCookie = CookieManager.getInstance().getCookie(SlApiClient.BASE_URL).orEmpty()
        if (liveCookie.isNotEmpty()) {
            prefs.edit().putString("campusCookie", liveCookie).apply()
        }
        binding.webCampus.evaluateJavascript(js) { raw ->
            if (raw.isNullOrBlank() || raw == "null") return@evaluateJavascript
            try {
                val clean = JSONObject(raw)
                val siteStr = clean.optString("siteInfo", "")
                val userStr = clean.optString("userBaseInfo", "")
                val loginStr = clean.optString("loginData", "")
                val hookTok = clean.optString("hookToken", "")
                val lastRechId = clean.optString("lastRechId", "")
                val lastCustNo = clean.optString("lastCustNo", "")
                val editor = prefs.edit()
                if (hookTok.isNotEmpty() && hookTok != "null") {
                    editor.putString("sessionToken", hookTok)
                }
                if (lastRechId.isNotEmpty() && lastRechId != "null") {
                    editor.putString("saved_rechMerMapId", lastRechId)
                }
                if (lastCustNo.isNotEmpty() && lastCustNo != "null") {
                    editor.putString("saved_accountNo", lastCustNo)
                }
                if (siteStr.startsWith("{")) {
                    val siteObj = JSONObject(siteStr)
                    val sess = siteObj.optString("sessionToken", "")
                    if (sess.isNotEmpty() && sess != "null") editor.putString("sessionToken", sess)
                    editor.putString("siteId", siteObj.optString("site_id", "4611"))
                    editor.putString("merchantId", siteObj.optString("current_merchant_id", "115263"))
                }
                if (userStr.startsWith("{")) {
                    val userObj = JSONObject(userStr)
                    val uid = userObj.optString("userInfoId", "")
                    if (uid.isNotEmpty() && uid != "null") editor.putString("userInfoId", uid)
                    val uname = userObj.optString("userName", "").ifEmpty { userObj.optString("custName", "") }
                    if (uname.isNotEmpty() && uname != "null") editor.putString("userName", uname)
                    val sess2 = userObj.optString("sessionToken", "")
                    if (sess2.isNotEmpty() && sess2 != "null") editor.putString("sessionToken", sess2)
                }
                if (loginStr.startsWith("{")) {
                    val lObj = JSONObject(loginStr)
                    val sess3 = lObj.optString("sessionToken", "").ifEmpty { lObj.optString("token", "") }
                    if (sess3.isNotEmpty() && sess3 != "null") editor.putString("sessionToken", sess3)
                }
                if (prefs.getString("sessionToken", "") == "null") editor.remove("sessionToken")
                editor.apply()
                refreshSessionStatusUi()
            } catch (_: Exception) {
            }
        }
    }

    private fun refreshSessionStatusUi() {
        val sess = prefs.getString("sessionToken", "").orEmpty()
        val uid = prefs.getString("userInfoId", "").orEmpty()
        val uname = prefs.getString("userName", "").orEmpty()
        val portalLogged = prefs.getBoolean("portal_logged", false)
        val bldg = binding.etBuildingNo.text?.toString()?.trim().orEmpty()
        val roomPart = binding.etAccountNo.text?.toString()?.trim().orEmpty()
        val fullRoom = buildFullRoomNo(bldg, roomPart)
        val roomLabel = if (fullRoom.isNotEmpty()) "$fullRoom 宿舍" else "点击设置宿舍与电费充值"
        binding.tvHeroRoom.text = roomLabel
        binding.tvElecDetailRoom.text = if (fullRoom.isNotEmpty()) "$fullRoom 宿舍 · 实时电量" else "未设置宿舍房号"
        val savedPower = prefs.getString("saved_power", "").orEmpty()
        val savedBal = prefs.getString("saved_balance", "").orEmpty()
        val powerDisplay = if (savedPower.isNotEmpty()) savedPower else "-- 度"
        binding.tvHeroElecPower.text = powerDisplay
        binding.tvElecDetailPower.text = powerDisplay

        if (sess.isNotEmpty()) {
            binding.tvHeroBadge.text = "● 电费充值已就绪"
            binding.btnGoLogin.text = "电费充值 ›"
            binding.tvSessionStatus.text = if (savedBal.isNotEmpty()) {
                "当前余额：$savedBal · 点卡片进入电费充值（默认微信支付）"
            } else {
                "点左侧刷新电量，或点击卡片进入原生电费充值页"
            }
        } else {
            binding.tvHeroBadge.text = "● 电费充值未登录"
            binding.btnGoLogin.text = "去设置 ›"
            binding.tvSessionStatus.text = "点卡片填入电费充值账号与宿舍号，全程原生操作"
        }

        binding.tvDualLoginInfo.text =
            "官网：${if (portalLogged) "已登录" else "未登录"}  |  电费充值：${if (sess.isNotEmpty()) "已登录" else "未登录"}"
    }

    private fun buildFullRoomNo(building: String, room: String): String {
        val b = building.filter { it.isDigit() }
        val r = room.trim()
        if (r.isEmpty()) return ""
        if (b.isNotEmpty() && r.length <= 3 && !r.startsWith(b)) return b + r
        return r
    }

    private fun resolveTargetElecKeywords(campus: String, building: String): List<String> {
        val b = building.trim()
        val num = b.filter { it.isDigit() }.toIntOrNull()
        return when (campus) {
            "beijing" -> {
                if (b.contains("香樟") || num == 3 || num == 4) {
                    listOf("香樟苑", "3、4号楼")
                } else {
                    listOf("紫金苑", "1、2、5-14")
                }
            }
            "xiaohu" -> listOf("萧湖校区电费", "萧湖")
            else -> { // meicheng
                when {
                    b.contains("梅苑") || num == 7 || num == 8 -> listOf("梅苑", "7、8号楼")
                    num == 25 || num == 26 || num == 43 -> listOf("25、26、43")
                    else -> listOf("15-24", "31-42")
                }
            }
        }
    }

    private fun updateCampusChipsUi() {
        val primary = AppThemePalette.fromId(prefs.getString("themeId", AppThemePalette.SKY_BLUE.id)).primaryColor
        val normalBg = ContextCompat.getDrawable(this, R.drawable.bg_pill)
        val mainColor = ContextCompat.getColor(this, R.color.text_main)
        val list = listOf(
            "beijing" to binding.chipCampusBeijing,
            "meicheng" to binding.chipCampusMeicheng,
            "xiaohu" to binding.chipCampusXiaohu
        )
        val density = resources.displayMetrics.density
        list.forEach { (key, view) ->
            if (key == selectedElecCampus) {
                view.background = GradientDrawable().apply {
                    setColor(primary)
                    cornerRadius = 12f * density
                }
                view.setTextColor(Color.WHITE)
            } else {
                view.background = normalBg
                view.setTextColor(mainColor)
            }
        }
    }

    // ==================== 校园卡（一卡通余额、消费记录、挂失、充值） ====================

    private fun refreshEcardDataAsync(silent: Boolean) {
        val idToken = prefs.getString("superapp_idToken", "").orEmpty()
        if (idToken.isEmpty()) {
            if (!silent) {
                val hasDomBal = prefs.getString("ecard_balance", "").orEmpty().isNotEmpty()
                if (hasDomBal) {
                    refreshEcardUiFromPrefs()
                    Toast.makeText(this, "已展示本地同步的校园卡信息", Toast.LENGTH_SHORT).show()
                } else {
                    syncEcardHeadless()
                }
            }
            return
        }
        fetchEcardFromApiOnly(idToken, silent)
    }

    private fun fetchEcardFromApiOnly(idToken: String, silent: Boolean) {
        val now = System.currentTimeMillis()
        if (now - lastEcardApiSyncMs < 2500L) return
        lastEcardApiSyncMs = now
        thread {
            try {
                val ecard = PortalApiClient.fetchMyECard(idToken)
                val todayStr = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date())
                val realWeek = PortalApiClient.fetchCurrentTeachingWeek(idToken, todayStr)
                runOnUiThread {
                    if (realWeek != null && realWeek in 1..ScheduleManager.MAX_WEEK) {
                        ScheduleManager.setCurrentRealWeek(this, realWeek)
                        currentWeek = realWeek
                        binding.tvWeekTitle.text = "第 $currentWeek 周"
                        setupGreetingHeader()
                        renderTodayTab()
                        renderScheduleGrid()
                    }
                    if (ecard.balance.isNotEmpty()) {
                        val recSb = StringBuilder()
                        ecard.records.take(8).forEach { r ->
                            recSb.append("${r.time}  ${r.address}  ${r.amount}元\n")
                        }
                        prefs.edit()
                            .putString("ecard_balance", ecard.balance)
                            .putString("ecard_month_balance", ecard.monthBalance)
                            .putString("ecard_records_text", recSb.toString().trim())
                            .apply()
                        markSyncedToday("ecard")
                        refreshEcardUiFromPrefs()
                        if (headlessEcardSync) {
                            headlessEcardSync = false
                            binding.webPortal.removeCallbacks(ecardSyncTimeoutRunnable)
                            releaseHeadlessWeb(isCampus = false)
                        }
                        if (!silent) Toast.makeText(this, "校园卡余额已更新：${ecard.balance}元", Toast.LENGTH_SHORT).show()
                    } else if (!silent) {
                        refreshEcardUiFromPrefs()
                    }
                }
            } catch (e: Exception) {
                if (!silent) runOnUiThread {
                    if (prefs.getString("ecard_balance", "").orEmpty().isNotEmpty()) {
                        refreshEcardUiFromPrefs()
                        Toast.makeText(this, "已展示官网同步的校园卡余额", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(this, "刷新校园卡：请先确认官网已登录", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    private fun refreshEcardUiFromPrefs() {
        val bal = prefs.getString("ecard_balance", "").orEmpty()
        val mBal = prefs.getString("ecard_month_balance", "").orEmpty()
        val recText = prefs.getString("ecard_records_text", "").orEmpty()
        val portalU = AccountManager.getActiveAccount(this)?.portalUser.orEmpty()
        binding.tvEcardDetailUser.text = if (portalU.isNotEmpty()) "绑定学号：$portalU" else "官网门户实时余额同步"
        if (bal.isNotEmpty()) {
            binding.tvEcardBalance.text = "¥ $bal"
            binding.tvEcardMonthInfo.text = "本月消费：¥${mBal.ifEmpty { "0.00" }} · 点卡片查看收支流水"
            binding.tvEcardDetailBalance.text = "¥ $bal"
            binding.tvEcardDetailMonth.text = "本月消费：¥${mBal.ifEmpty { "0.00" }}"
        } else {
            binding.tvEcardBalance.text = "¥ --.--"
            binding.tvEcardMonthInfo.text = "点右侧刷新获取一卡通余额与流水"
            binding.tvEcardDetailBalance.text = "¥ --.--"
            binding.tvEcardDetailMonth.text = "本月消费：-- 元"
        }
        binding.tvEcardRecentRecords.text = if (recText.isNotEmpty()) {
            recText
        } else {
            "暂无本地消费明细，请点右上「刷新余额」或进入官网首页自动同步"
        }
    }

    private fun setupCampusActions() {
        updateCampusChipsUi()
        listOf(
            "beijing" to binding.chipCampusBeijing,
            "meicheng" to binding.chipCampusMeicheng,
            "xiaohu" to binding.chipCampusXiaohu
        ).forEach { (key, view) ->
            view.setOnClickListener {
                selectedElecCampus = key
                prefs.edit().putString("saved_elec_campus", key).apply()
                updateCampusChipsUi()
            }
        }
        // 一级四气泡 -> 二级页切换（进入二级页时若当天未同步过则轻量拉一次，已同步过秒出缓存）
        binding.cardHero.setOnClickListener { openElecNativePage() }
        binding.btnGoLogin.setOnClickListener { openElecNativePage() }
        binding.cardEcardEntry.setOnClickListener { openEcardNativePage() }
        binding.btnEnterEcardPage.setOnClickListener { openEcardNativePage() }
        binding.cardPickupEntry.setOnClickListener { openPickupNativePage() }
        binding.btnEnterPickupPage.setOnClickListener { openPickupNativePage() }
        binding.btnBubblePickupCainiao.setOnClickListener { PickupLauncherHelper.open(this, PickupLauncherHelper.Destination.CAINIAO) }
        binding.btnBubblePickupTaobao.setOnClickListener { PickupLauncherHelper.open(this, PickupLauncherHelper.Destination.TAOBAO) }
        binding.btnBubblePickupPdd.setOnClickListener { PickupLauncherHelper.open(this, PickupLauncherHelper.Destination.PINDUODUO) }
        binding.btnBackFromElec.setOnClickListener { showCampusSubPage(0) }
        binding.btnBackFromEcard.setOnClickListener { showCampusSubPage(0) }
        binding.btnBackFromRun.setOnClickListener { showCampusSubPage(0) }
        binding.btnBackFromEdu.setOnClickListener { showCampusSubPage(0) }
        binding.btnBackFromPickup.setOnClickListener { showCampusSubPage(0) }
        setupPickupDetailUi()

        binding.btnRefreshMorningRun.setOnClickListener { syncMorningRunHeadless(force = true) }
        binding.btnRunOpenWeb.setOnClickListener {
            openPortalSmartService("url_morning_run", "阳光晨跑", PORTAL_URL)
        }

        // 教务原生二级页操作
        binding.btnRefreshEduData.setOnClickListener { syncEduCenterHeadless(targetKind = "考试安排", force = true) }
        binding.btnEduRefreshExam.setOnClickListener { syncEduCenterHeadless(targetKind = "考试安排", force = true) }
        binding.btnEduOpenWeb.setOnClickListener {
            openPortalSmartService("url_edu_home", "教务系统", PORTAL_URL)
        }
        binding.btnEduGotoGrid.setOnClickListener {
            binding.bottomNav.selectedItemId = R.id.nav_schedule
        }
        binding.btnEduForceSyncSchedule.setOnClickListener {
            syncScheduleHeadless(force = true)
        }

        binding.btnElecSetup.setOnClickListener { showElecAccountSetupDialog(afterSaveStartAuto = false) }
        binding.btnQueryElec.setOnClickListener { startElecAutomation(autoPay = false) }
        binding.btnQueryElecDetail.setOnClickListener { startElecAutomation(autoPay = false) }

        // 一卡通二级页（余额 + 收支明细 + 企业微信充值提示气泡 + 优化挂失弹窗 + 刷新）
        binding.btnRefreshEcard.setOnClickListener { refreshEcardDataAsync(silent = false) }
        binding.btnRefreshEcardDetail.setOnClickListener { refreshEcardDataAsync(silent = false) }
        binding.btnEcardRecords.setOnClickListener { showEcardRecordsDialogOrSync() }
        binding.btnEcardRechargeTip.setOnClickListener { showEcardWecomRechargeBubble() }
        binding.btnEcardLoss.setOnClickListener { showEcardLossOptimizeDialog() }

        binding.rowRunToday.setOnClickListener { showMorningRunRowDetail("晨跑 · 当日签到", prefs.getString("run_today_status", "").orEmpty(), "") }
        binding.rowRunHistory.setOnClickListener { showMorningRunRowDetail("晨跑 · 历史签到", prefs.getString("run_records_text", "").orEmpty(), "") }
        binding.rowRunReq.setOnClickListener { showMorningRunRowDetail("晨跑 · 签到要求", prefs.getString("run_req_text", "").orEmpty(), "") }
        binding.rowActToday.setOnClickListener { showMorningRunRowDetail("课外活动 · 当日签到", prefs.getString("act_today_status", "").orEmpty(), "") }
        binding.rowActHistory.setOnClickListener { showMorningRunRowDetail("课外活动 · 历史签到", prefs.getString("activity_records_text", "").orEmpty(), "") }
        binding.rowActReq.setOnClickListener { showMorningRunRowDetail("课外活动 · 签到要求", prefs.getString("act_req_text", "").orEmpty(), "") }

        // 教务与阳光晨跑·课外活动入口：一级气泡展示当日晨跑/活动状态，教务操作放入二级页
        binding.cardCampusPortalHub.setOnClickListener {
            openEduNativePage(autoSyncKind = null)
        }
        binding.btnCampusRefreshRun.setOnClickListener {
            syncMorningRunHeadless(force = true)
        }
        binding.rowCampusHubRunStatus.setOnClickListener {
            openMorningRunNativePage(autoSync = false)
        }
        binding.rowCampusHubActStatus.setOnClickListener {
            openMorningRunNativePage(autoSync = false)
        }
        binding.btnEduSchedule.setOnClickListener {
            syncScheduleHeadless(force = true)
        }
        binding.btnEduExam.setOnClickListener {
            syncEduCenterHeadless(targetKind = "考试安排", force = true)
        }
        binding.btnEduHome.setOnClickListener {
            openEduNativePage(autoSyncKind = null)
        }

        // 校园服务四气泡自定义颜色（点击右上角「气泡配色」或长按任意气泡卡片）
        binding.btnCustomizeBubbles.setOnClickListener { showBubbleColorDialog(0) }
        binding.cardHero.setOnLongClickListener { showBubbleColorDialog(0); true }
        binding.cardEcardEntry.setOnLongClickListener { showBubbleColorDialog(1); true }
        binding.cardCampusPortalHub.setOnLongClickListener { showBubbleColorDialog(2); true }
        binding.cardPickupEntry.setOnLongClickListener { showBubbleColorDialog(3); true }

        listOf(
            binding.chip20 to "20",
            binding.chip50 to "50",
            binding.chip100 to "100",
            binding.chip200 to "200"
        ).forEach { (view, amt) ->
            view.setOnClickListener { binding.etAmount.setText(amt) }
        }

        binding.btnSubmitOrder.setOnClickListener { startElecAutomation(autoPay = true) }
    }

    private fun showElecAccountSetupDialog(afterSaveStartAuto: Boolean) {
        val acc = AccountManager.getActiveAccount(this)
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val etCampusU = styledEditText("电费充值账号（手机号）", acc?.campusUser.orEmpty())
        val etCampusP = styledEditText("电费充值密码", acc?.campusPass.orEmpty(), isPassword = true)
        val spCampus = styledSpinner(
            listOf("北京路校区", "枚乘路校区", "萧湖校区"),
            when (selectedElecCampus) { "beijing" -> 0; "xiaohu" -> 2; else -> 1 }
        )
        val etBldg = styledEditText("宿舍楼号 (如 36 或 4 或 7)", binding.etBuildingNo.text?.toString().orEmpty())
        val etRoom = styledEditText("宿舍号 (如 101 或完整楼号+房号)", binding.etAccountNo.text?.toString().orEmpty())
        wrap.addView(etCampusU); wrap.addView(etCampusP); wrap.addView(spCampus); wrap.addView(etBldg); wrap.addView(etRoom)

        buildRoundedDialog("电费充值与宿舍设置（全后台自动点选）", wrap, "保存并应用") {
            val cu = etCampusU.text.toString().trim()
            val cp = etCampusP.text.toString()
            val campusCredsChanged = (cu != acc?.campusUser.orEmpty()) || (cp != acc?.campusPass.orEmpty())
            if (cu.isNotEmpty() && cp.isNotEmpty()) {
                val cur = AccountManager.getActiveAccount(this)
                val updated = AccountManager.SavedAccount(
                    id = cur?.id ?: "acc_${System.currentTimeMillis()}",
                    label = cur?.label?.ifBlank { cu } ?: cu,
                    portalUser = cur?.portalUser ?: "",
                    portalPass = cur?.portalPass ?: "",
                    campusUser = cu,
                    campusPass = cp
                )
                AccountManager.saveOrUpdateAccount(this, updated)
                renderSavedAccounts()
            }
            selectedElecCampus = when (spCampus.selectedItemPosition) { 0 -> "beijing"; 2 -> "xiaohu"; else -> "meicheng" }
            val bStr = etBldg.text.toString().trim()
            val rStr = etRoom.text.toString().trim()
            binding.etBuildingNo.setText(bStr)
            binding.etAccountNo.setText(rStr)
            prefs.edit()
                .putString("saved_elec_campus", selectedElecCampus)
                .putString("saved_buildingNo", bStr)
                .putString("saved_accountNo", rStr)
                .apply()
            updateCampusChipsUi()
            refreshSessionStatusUi()
            val hasRoom = bStr.isNotEmpty() && rStr.isNotEmpty()
            val sessEmpty = prefs.getString("sessionToken", "").orEmpty().isEmpty()
            if (cu.isNotEmpty() && cp.isNotEmpty() && (campusCredsChanged || sessEmpty)) {
                verifyCampusLoginHeadless(
                    startElecAfter = afterSaveStartAuto || hasRoom,
                    forceResetSession = campusCredsChanged
                )
            } else if (afterSaveStartAuto || hasRoom) {
                startElecAutomation(autoPay = false)
            }
        }
    }

    private fun syncScheduleHeadless(force: Boolean = false, silent: Boolean = false) {
        if (!ensureEduManualLogin(silent = silent)) return
        if (!force && isSyncedThisWeek("schedule") && ScheduleManager.getCourses(this).isNotEmpty()) {
            if (!silent) Toast.makeText(this, "本周课表已同步，如需更新请手动抓取", Toast.LENGTH_SHORT).show()
            return
        }
        val acc = AccountManager.getActiveAccount(this)
        val hasPortalCreds = !acc?.portalUser.isNullOrBlank() && !acc?.portalPass.isNullOrBlank()
        if (!prefs.getBoolean("portal_logged", false) && !hasPortalCreds) {
            if (!silent) showNativeLoginDialog(title = "登录学校官网后自动同步课表", focusCampus = false)
            return
        }
        headlessScheduleSync = true
        headlessScheduleSyncSilent = silent
        binding.webPortal.removeCallbacks(scheduleSyncTimeoutRunnable)
        binding.webPortal.postDelayed(scheduleSyncTimeoutRunnable, 28000L)
        if (!silent) Toast.makeText(this, "正在后台静默抓取全学期课表...", Toast.LENGTH_SHORT).show()
        activateHeadlessWeb(isCampus = false)
        val saved = prefs.getString("url_edu_schedule", "").orEmpty()
        val isValidVpnUrl = (saved.startsWith("https://vpn.hau.edu.cn/https/") ||
            saved.startsWith("https://vpn.hau.edu.cn/http/") ||
            saved.startsWith("https://vpn.hau.edu.cn/enlink/")) && !saved.contains("/info/")
        if (isValidVpnUrl) {
            pendingPortalClickText = null
            binding.webPortal.loadUrl(saved)
        } else {
            pendingPortalClickText = "学期理论课表"
            binding.webPortal.loadUrl(PORTAL_URL)
        }
    }

    private fun syncEcardHeadless() {
        val acc = AccountManager.getActiveAccount(this)
        val hasPortalCreds = !acc?.portalUser.isNullOrBlank() && !acc?.portalPass.isNullOrBlank()
        if (!prefs.getBoolean("portal_logged", false) && !hasPortalCreds) {
            showNativeLoginDialog(title = "登录学校官网后同步校园卡", focusCampus = false)
            return
        }
        headlessEcardSync = true
        binding.webPortal.removeCallbacks(ecardSyncTimeoutRunnable)
        binding.webPortal.postDelayed(ecardSyncTimeoutRunnable, 22000L)
        Toast.makeText(this, "正在后台同步校园卡余额与流水...", Toast.LENGTH_SHORT).show()
        activateHeadlessWeb(isCampus = false)
        binding.webPortal.loadUrl(PORTAL_URL)
    }

    private fun resolveTargetElecMerId(campus: String, building: String): String {
        val b = building.trim()
        val num = b.filter { it.isDigit() }.toIntOrNull()
        return when (campus) {
            "beijing" -> if (b.contains("香樟") || num == 3 || num == 4) "391" else "385"
            "xiaohu" -> "393"
            else -> when {
                b.contains("梅苑") || num == 7 || num == 8 -> "394"
                num == 25 || num == 26 || num == 43 -> "387"
                else -> "388"
            }
        }
    }

    // ==================== 按天缓存控制 & 后台轻量无头调度（彻底解决卡顿） ====================

    private fun todayTag(): String = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date())

    private fun isSyncedToday(moduleKey: String): Boolean =
        prefs.getString("sync_date_$moduleKey", "") == todayTag()

    private fun markSyncedToday(moduleKey: String) {
        prefs.edit().putString("sync_date_$moduleKey", todayTag()).apply()
    }

    private fun weekTag(): String {
        val cal = Calendar.getInstance(Locale.CHINA).apply {
            firstDayOfWeek = Calendar.MONDAY
            minimalDaysInFirstWeek = 4
        }
        val year = cal.get(Calendar.YEAR)
        val week = cal.get(Calendar.WEEK_OF_YEAR)
        val month = cal.get(Calendar.MONTH)
        val adjYear = if (month == Calendar.DECEMBER && week == 1) year + 1
        else if (month == Calendar.JANUARY && week >= 52) year - 1
        else year
        return "$adjYear-W$week"
    }

    private fun isSyncedThisWeek(moduleKey: String): Boolean =
        prefs.getString("sync_week_$moduleKey", "") == weekTag()

    private fun markSyncedThisWeek(moduleKey: String) {
        prefs.edit().putString("sync_week_$moduleKey", weekTag()).apply()
    }

    private fun maybeRunPendingScheduleAfterEdu() {
        if (!pendingScheduleAfterEdu) return
        pendingScheduleAfterEdu = false
        if (currentTab == R.id.nav_portal) return
        binding.webPortal.postDelayed({
            if (!headlessScheduleSync && currentTab != R.id.nav_portal) {
                syncScheduleHeadless(force = false, silent = true)
            }
        }, 350L)
    }

    private fun goToPortalForManualLogin(targetName: String) {
        clearBackgroundPortalAutomationForManualBrowse()
        showBrowserTab(campusMode = false, targetUrl = PORTAL_URL, title = "官网 · 请手动登录「$targetName」")
        Toast.makeText(this, "请在官网页面手动登录并点击进入一次「$targetName」", Toast.LENGTH_LONG).show()
    }

    private fun ensureMorningRunManualLogin(): Boolean {
        if (prefs.getBoolean("morning_run_manual_logged", false)) return true
        showRoundedMessageDialog(
            title = "请在官网手动登录阳光晨跑",
            message = "第一次使用阳光晨跑与课外活动功能前，请先前往「官网」手动登录并点击进入一次「阳光晨跑」，完成首次登录后即可正常查看与同步数据。",
            posText = "去官网登录",
            negText = "稍后再说"
        ) {
            goToPortalForManualLogin("阳光晨跑")
        }
        return false
    }

    private fun ensureEduManualLogin(silent: Boolean = false): Boolean {
        if (prefs.getBoolean("edu_manual_logged", false)) return true
        if (silent) return false
        showRoundedMessageDialog(
            title = "请在官网手动登录教务系统",
            message = "第一次使用教务系统（学期课表、考试通知）前，请先前往「官网」手动登录并点击进入一次「教务系统」，完成首次登录后即可正常自动同步数据。",
            posText = "去官网登录",
            negText = "稍后再说"
        ) {
            goToPortalForManualLogin("教务系统")
        }
        return false
    }

    private fun activateHeadlessWeb(isCampus: Boolean) {
        if (isCampus) {
            headlessCampusActive = true
            binding.webCampus.visibility = View.VISIBLE
            binding.webCampus.onResume()
            if (!headlessPortalActive && currentTab != R.id.nav_portal) {
                binding.webPortal.visibility = View.GONE
                binding.webPortal.onPause()
            }
        } else {
            headlessPortalActive = true
            lastPortalLoadWasHeadless = true
            binding.webPortal.visibility = View.VISIBLE
            binding.webPortal.onResume()
            if (!headlessCampusActive && currentTab != R.id.nav_portal) {
                binding.webCampus.visibility = View.GONE
                binding.webCampus.onPause()
            }
        }
        if (currentTab != R.id.nav_portal) {
            binding.layoutBrowser.visibility = View.VISIBLE
            binding.layoutBrowser.alpha = 0.01f
            when (currentTab) {
                R.id.nav_campus -> binding.layoutCampusHub.bringToFront()
                R.id.nav_today -> binding.layoutToday.bringToFront()
                R.id.nav_schedule -> binding.layoutSchedule.bringToFront()
                R.id.nav_settings -> binding.layoutSettings.bringToFront()
            }
        }
    }

    private fun releaseHeadlessWeb(isCampus: Boolean) {
        if (isCampus) {
            headlessCampusActive = false
            if (currentTab != R.id.nav_portal) {
                binding.webCampus.loadUrl("about:blank")
                binding.webCampus.onPause()
                binding.webCampus.visibility = View.GONE
            }
        } else {
            headlessPortalActive = false
            if (currentTab != R.id.nav_portal) {
                binding.webPortal.onPause()
                binding.webPortal.visibility = View.GONE
            }
        }
        if (!headlessCampusActive && !headlessPortalActive && currentTab != R.id.nav_portal) {
            binding.layoutBrowser.visibility = View.GONE
            binding.layoutBrowser.alpha = 1f
        }
    }

    private fun releaseHeadlessWebViews() {
        releaseHeadlessWeb(isCampus = true)
        releaseHeadlessWeb(isCampus = false)
    }

    private fun openElecNativePage() {
        showCampusSubPage(1)
        if (binding.bottomNav.selectedItemId != R.id.nav_campus) {
            preserveCampusSubPageOnce = true
            binding.bottomNav.selectedItemId = R.id.nav_campus
        }
        val sess = prefs.getString("sessionToken", "").orEmpty()
        val acc = AccountManager.getActiveAccount(this)
        val hasCreds = !acc?.campusUser.isNullOrBlank() && !acc?.campusPass.isNullOrBlank()
        if (sess.isEmpty() && !hasCreds) {
            showNativeLoginDialog(
                title = "电费充值账号登录",
                focusCampus = true,
                afterCampusSuccessStartElec = true
            )
            return
        }
        if (!isSyncedToday("elec") && sess.isNotEmpty()) {
            startElecAutomation(autoPay = false)
        }
    }

    private fun openPickupNativePage() {
        showCampusSubPage(5)
        if (binding.bottomNav.selectedItemId != R.id.nav_campus) {
            preserveCampusSubPageOnce = true
            binding.bottomNav.selectedItemId = R.id.nav_campus
        }
    }

    private fun setupPickupDetailUi() {
        val density = resources.displayMetrics.density
        fun addServiceRow(container: LinearLayout, dest: PickupLauncherHelper.Destination) {
            val accentColor = Color.parseColor(dest.accentHex)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding((14 * density).toInt(), (13 * density).toInt(), (12 * density).toInt(), (13 * density).toInt())
                background = GradientDrawable().apply {
                    setColor(ContextCompat.getColor(this@MainActivity, R.color.card_bg))
                    cornerRadius = 14f * density
                    setStroke((1 * density).toInt(), ContextCompat.getColor(this@MainActivity, R.color.card_stroke))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (10 * density).toInt() }
                isClickable = true
                isFocusable = true
                contentDescription = "打开${dest.title}"
                setOnClickListener { PickupLauncherHelper.open(this@MainActivity, dest) }
            }
            val badge = TextView(this).apply {
                text = dest.mark
                textSize = 17f
                setTextColor(Color.WHITE)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    setColor(accentColor)
                    cornerRadius = 10f * density
                }
                layoutParams = LinearLayout.LayoutParams((38 * density).toInt(), (38 * density).toInt())
            }
            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding((12 * density).toInt(), 0, (8 * density).toInt(), 0)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                addView(TextView(this@MainActivity).apply {
                    text = dest.title
                    textSize = 15f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_main))
                })
                addView(TextView(this@MainActivity).apply {
                    text = dest.subtitle
                    textSize = 12f
                    setPadding(0, (2 * density).toInt(), 0, 0)
                    setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_sub))
                })
            }
            val arrow = TextView(this).apply {
                text = "›"
                textSize = 24f
                setTextColor(accentColor)
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams((24 * density).toInt(), (38 * density).toInt())
            }
            row.addView(badge)
            row.addView(texts)
            row.addView(arrow)
            container.addView(row)
        }

        fun addPinButton(container: LinearLayout, dest: PickupLauncherHelper.Destination) {
            val btn = TextView(this).apply {
                text = dest.pinLabel
                textSize = 12.5f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_main))
                gravity = Gravity.CENTER
                background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_pill)
                isClickable = true
                isFocusable = true
                contentDescription = "将${dest.title}添加到桌面"
                setOnClickListener { PickupLauncherHelper.pinShortcut(this@MainActivity, dest) }
            }
            val lp = LinearLayout.LayoutParams(0, (44 * density).toInt(), 1f).apply {
                if (container.childCount > 0) marginStart = (8 * density).toInt()
            }
            container.addView(btn, lp)
        }

        binding.listPickupCodeEntries.removeAllViews()
        listOf(
            PickupLauncherHelper.Destination.CAINIAO,
            PickupLauncherHelper.Destination.TAOBAO,
            PickupLauncherHelper.Destination.PINDUODUO
        ).forEach { addServiceRow(binding.listPickupCodeEntries, it) }

        binding.listPickupPendingEntries.removeAllViews()
        listOf(
            PickupLauncherHelper.Destination.TAOBAO_PENDING,
            PickupLauncherHelper.Destination.PINDUODUO_PENDING
        ).forEach { addServiceRow(binding.listPickupPendingEntries, it) }

        binding.rowPickupPinPrimary.removeAllViews()
        listOf(
            PickupLauncherHelper.Destination.CAINIAO,
            PickupLauncherHelper.Destination.TAOBAO,
            PickupLauncherHelper.Destination.PINDUODUO
        ).forEach { addPinButton(binding.rowPickupPinPrimary, it) }

        binding.rowPickupPinPending.removeAllViews()
        listOf(
            PickupLauncherHelper.Destination.TAOBAO_PENDING,
            PickupLauncherHelper.Destination.PINDUODUO_PENDING
        ).forEach { addPinButton(binding.rowPickupPinPending, it) }
    }

    private fun openEcardNativePage() {
        showCampusSubPage(2)
        if (binding.bottomNav.selectedItemId != R.id.nav_campus) {
            preserveCampusSubPageOnce = true
            binding.bottomNav.selectedItemId = R.id.nav_campus
        }
        refreshEcardUiFromPrefs()
        if (!isSyncedToday("ecard") && prefs.getString("superapp_idToken", "").orEmpty().isNotEmpty()) {
            refreshEcardDataAsync(silent = true)
        }
    }

    private fun showEcardRecordsDialogOrSync() {
        val recs = prefs.getString("ecard_records_text", "").orEmpty()
        if (recs.isNotEmpty()) {
            showRoundedMessageDialog(
                title = "最近一卡通交易流水",
                message = recs + "\n\n（如需查询更早期历史记录，可在顶部点「全部流水」）",
                posText = "刷新流水",
                negText = "知道了"
            ) {
                refreshEcardDataAsync(silent = false)
            }
        } else {
            openPortalSmartService("url_ecard_records", "交易记录", PortalApiClient.URL_ECARD_HOME, ecardSubText = "交易记录")
        }
    }

    private fun showEcardWecomRechargeBubble() {
        val wecomPkg = "com.tencent.wework"
        val hasWecom = try {
            packageManager.getLaunchIntentForPackage(wecomPkg) != null
        } catch (_: Exception) {
            false
        }
        showRoundedMessageDialog(
            title = "校园卡充值提示",
            message = "淮安大学一卡通暂不支持在外部网页或第三方应用内直接充值。\n\n请在手机「企业微信」App 中进入学校工作台「校园卡 / 一卡通」完成官方余额充值。",
            posText = if (hasWecom) "打开企业微信" else "知道了",
            negText = if (hasWecom) "知道了" else null
        ) {
            if (!hasWecom) return@showRoundedMessageDialog
            try {
                val itn = packageManager.getLaunchIntentForPackage(wecomPkg)
                if (itn != null) {
                    itn.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(itn)
                }
            } catch (_: Exception) {
                Toast.makeText(this, "请手动打开企业微信充值", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun showEcardLossOptimizeDialog() {
        val bal = prefs.getString("ecard_balance", "").orEmpty().ifEmpty { "--.--" }
        showRoundedMessageDialog(
            title = "校园卡紧急挂失",
            message = "当前余额：¥ $bal\n\n确认挂失后，您的实体校园卡将立即冻结消费，防止卡片遗失被盗刷。\n\n说明：挂失后如找回卡片，请通过企业微信一卡通或校内自助终端解挂。是否通过已登录的官方一卡通通道办理挂失？",
            posText = "立即前往挂失",
            negText = "取消"
        ) {
            Toast.makeText(this, "正在免密进入官方校园卡挂失页面...", Toast.LENGTH_SHORT).show()
            openPortalSmartService("url_ecard_loss", "校园卡挂失", PortalApiClient.URL_ECARD_HOME, ecardSubText = "挂失")
        }
    }

    // ==================== 教务中心原生前端（课表·考试·选课，当天只同步一次） ====================

    private fun openEduNativePage(autoSyncKind: String?) {
        if (!ensureEduManualLogin(silent = false)) return
        showCampusSubPage(4)
        if (binding.bottomNav.selectedItemId != R.id.nav_campus) {
            preserveCampusSubPageOnce = true
            binding.bottomNav.selectedItemId = R.id.nav_campus
        }
        refreshEduCenterUiFromPrefs()
        val hasExam = prefs.getString("edu_exams_text", "").orEmpty().isNotEmpty()
        if (autoSyncKind != null && (!isSyncedToday("edu") || !hasExam)) {
            syncEduCenterHeadless(targetKind = autoSyncKind, force = false)
        }
    }

    private fun refreshEduCenterUiFromPrefs() {
        val coursesCount = ScheduleManager.getCourses(this).size
        val realW = ScheduleManager.getCurrentRealWeek(this)
        val syncStamp = if (isSyncedToday("edu")) "今日已同步" else "待同步"
        binding.tvEduSyncSummary.text = "校历第 $realW 周 · 已导入 1-18 周共 $coursesCount 门课 · 教务状态：$syncStamp"
        val examTxt = prefs.getString("edu_exams_text", "").orEmpty()
        binding.tvEduExamsList.text = examTxt.ifEmpty { "尚未拉取考试安排，点击「同步考试」或「手动刷新」读取真实考场数据" }
    }

    private fun syncEduCenterHeadless(targetKind: String, force: Boolean, silent: Boolean = false) {
        if (!ensureEduManualLogin(silent = silent)) {
            maybeRunPendingScheduleAfterEdu()
            return
        }
        if (!force && isSyncedToday("edu") && prefs.getString("edu_exams_text", "").orEmpty().isNotEmpty()) {
            refreshEduCenterUiFromPrefs()
            maybeRunPendingScheduleAfterEdu()
            return
        }
        eduDataAutoSync = true
        eduExamFormalCache = ""
        eduExamQuizCache = ""
        if (!silent) Toast.makeText(this, "正在同步正式考试与随堂考试...", Toast.LENGTH_SHORT).show()
        thread {
            try {
                val res = PortalApiClient.fetchEduExamsNative()
                appendDebugTrace("HygxyEdu", "native => needAuth=${res.needAuth} ${res.debugNote}")
                if (!res.needAuth) {
                    val combined = "【考试安排查询】\n${res.formalText}\n\n【随堂考试查询】\n${res.quizText}"
                    runOnUiThread {
                        EduBridge().onEduExtraData("exam", combined)
                        if (!silent) Toast.makeText(this, "已同步最新考试安排与随堂考试", Toast.LENGTH_SHORT).show()
                    }
                    return@thread
                }
            } catch (e: Exception) {
                appendDebugTrace("HygxyEdu", "native err=${e.message}")
            }
            runOnUiThread {
                val acc = AccountManager.getActiveAccount(this)
                val hasPortalCreds = !acc?.portalUser.isNullOrBlank() && !acc?.portalPass.isNullOrBlank()
                if (silent && !prefs.getBoolean("portal_logged", false) && !hasPortalCreds) {
                    eduDataAutoSync = false
                    maybeRunPendingScheduleAfterEdu()
                    return@runOnUiThread
                }
                binding.webPortal.removeCallbacks(eduSyncTimeoutRunnable)
                binding.webPortal.postDelayed(eduSyncTimeoutRunnable, 28000L)
                activateHeadlessWeb(isCampus = false)
                val savedEdu = prefs.getString("url_edu_home", "").orEmpty()
                val entryUrl = when {
                    savedEdu.contains("xsMain") || savedEdu.contains("jsxsd") -> savedEdu
                    prefs.getBoolean("portal_logged", false) -> EDU_MAIN_URL
                    else -> PORTAL_URL
                }
                pendingPortalClickText = "教务系统"
                binding.webPortal.loadUrl(entryUrl)
            }
        }
    }

    private fun extractEduInfoIfReady(url: String, retryCount: Int = 0) {
        if (!eduDataAutoSync) return
        if (retryCount > 24) {
            eduDataAutoSync = false
            binding.webPortal.removeCallbacks(eduSyncTimeoutRunnable)
            if (eduExamFormalCache.isNotEmpty()) {
                EduBridge().onEduExtraData("exam", "【考试安排查询】\n$eduExamFormalCache\n\n【随堂考试查询】\n（查询超时或暂未公布）")
            } else {
                releaseHeadlessWeb(isCampus = false)
                maybeRunPendingScheduleAfterEdu()
            }
            return
        }
        val js = """
            (function(){
              function collectDocs(win) {
                var docs = [];
                try { if (win.document) docs.push(win.document); } catch(e) {}
                try {
                  var fs = win.document.querySelectorAll('iframe, frame');
                  for (var i = 0; i < fs.length; i++) {
                    if (fs[i].contentWindow) docs = docs.concat(collectDocs(fs[i].contentWindow));
                  }
                } catch(e) {}
                return docs;
              }
              function clickInDocs(docs, label) {
                for (var d = 0; d < docs.length; d++) {
                  var els = Array.from(docs[d].querySelectorAll('a, li, span, div, button, input[type="button"], input[type="submit"]'));
                  var hit = els.find(function(e){
                    var t = (e.innerText || e.value || '').trim().replace(/\s+/g, '');
                    return t === label;
                  });
                  if (hit) { try { hit.click(); } catch(e) {} return true; }
                }
                return false;
              }
              function getDocUrl(dc) {
                try { return dc.location.href || ''; } catch(e) { return ''; }
              }
              var topW = window.top || window;
              var docs = collectDocs(window);
              // 1) 查找含查询表单的子页面（正式考试或随堂考试）
              for (var d = 0; d < docs.length; d++) {
                var dc = docs[d];
                var dUrl = getDocUrl(dc);
                var txt = (dc.body && dc.body.innerText) || '';
                if (txt.indexOf('学年学期') === -1) continue;
                // 避免误把左侧菜单当成子页标题：若自身是 iframe 子页，以子页 URL 或局部表头为准
                var isQuiz = dUrl.indexOf('stks') !== -1 || (d !== 0 && txt.indexOf('随堂考试查询') !== -1 && txt.indexOf('考试安排查询') === -1);
                var isFormal = !isQuiz && (dUrl.indexOf('ksap') !== -1 || dUrl.indexOf('xsksap') !== -1 || dUrl.indexOf('xsks') !== -1 || (d !== 0 && txt.indexOf('考试安排查询') !== -1));
                if (!isQuiz && !isFormal) continue;

                var qBtn = Array.from(dc.querySelectorAll('input[type="button"], input[type="submit"], button')).find(function(b){
                  return (b.value || b.innerText || '').replace(/\s+/g,'') === '查询';
                });
                var rows = Array.from(dc.querySelectorAll('table tr')).map(function(r){
                  return (r.innerText || '').trim().replace(/\s+/g, ' ');
                }).filter(function(t){
                  return t.length > 4 && !/学年学期|学期类别|序号\s*课程|未查询到数据|没有查询到/.test(t);
                });
                var hasEmptyMsg = /未查询到|没有查询到|暂无/.test(txt);

                if (!isQuiz) {
                  if (!topW.__hygxyFormalDone) {
                    if (qBtn && !topW.__hygxyFormalClicked) {
                      topW.__hygxyFormalClicked = true;
                      qBtn.click();
                      return 'WAIT_QUERY:formal';
                    }
                    if (rows.length === 0 && !hasEmptyMsg && !topW.__hygxyFormalWaitOnce) {
                      topW.__hygxyFormalWaitOnce = true;
                      return 'WAIT_QUERY:formal_table';
                    }
                    var formalRes = rows.length > 0 ? rows.slice(0, 20).join('\n') : '（本学期暂未公布正式考试）';
                    topW.__hygxyFormalDone = true;
                    topW.__hygxyFormalText = formalRes;
                    clickInDocs(docs, '我的考试');
                    clickInDocs(docs, '随堂考试查询');
                    return 'FORMAL_DONE:' + formalRes;
                  }
                } else {
                  if (qBtn && !topW.__hygxyQuizClicked) {
                    topW.__hygxyQuizClicked = true;
                    qBtn.click();
                    return 'WAIT_QUERY:quiz';
                  }
                  if (rows.length === 0 && !hasEmptyMsg && !topW.__hygxyQuizWaitOnce) {
                    topW.__hygxyQuizWaitOnce = true;
                    return 'WAIT_QUERY:quiz_table';
                  }
                  var quizRes = rows.length > 0 ? rows.slice(0, 20).join('\n') : '（本学期暂未公布随堂考试）';
                  topW.__hygxyQuizDone = true;
                  return 'QUIZ_DONE:' + quizRes;
                }
              }
              // 2) 已拿完正式考试但随堂考试页尚未打开 -> 继续点左侧「随堂考试查询」
              if (topW.__hygxyFormalDone && !topW.__hygxyQuizDone) {
                clickInDocs(docs, '我的考试');
                if (clickInDocs(docs, '随堂考试查询')) return 'WAIT_NAV:随堂考试查询';
              }
              // 3) 按照用户路径：教务首页 -> 右/左点「考试安排查询」 -> 左侧「考试报名」->「我的考试」->「考试安排查询」
              var allTxt = docs.map(function(dc){ return (dc.body && dc.body.innerText) || ''; }).join(' ');
              if (allTxt.indexOf('教务管理信息系统') !== -1 || allTxt.indexOf('我的考试') !== -1 || allTxt.indexOf('考试报名') !== -1 || url.indexOf('xsMain') !== -1 || url.indexOf('jsxsd') !== -1) {
                if (clickInDocs(docs, '考试安排查询')) return 'WAIT_NAV:考试安排查询';
                if (clickInDocs(docs, '我的考试')) return 'WAIT_NAV:我的考试';
                if (clickInDocs(docs, '考试报名')) return 'WAIT_NAV:考试报名';
              }
              return 'NONE:' + allTxt.replace(/\s+/g, ' ').slice(0, 60);
            })();
        """.trimIndent()
        binding.webPortal.postDelayed({
            binding.webPortal.evaluateJavascript(js) { raw ->
                val clean = raw?.trim()?.trim('"') ?: return@evaluateJavascript
                appendDebugTrace("HygxyEdu", "try=$retryCount => $clean")
                when {
                    clean.startsWith("WAIT_NAV:") || clean.startsWith("WAIT_QUERY:") ->
                        extractEduInfoIfReady(url, retryCount + 1)
                    clean.startsWith("FORMAL_DONE:") -> {
                        eduExamFormalCache = clean.removePrefix("FORMAL_DONE:").replace("\\n", "\n")
                        val combined = "【考试安排查询】\n$eduExamFormalCache" +
                            if (eduExamQuizCache.isNotEmpty()) "\n\n【随堂考试查询】\n$eduExamQuizCache" else "\n\n【随堂考试查询】\n正在查询随堂考试..."
                        prefs.edit().putString("edu_exams_text", combined).apply()
                        markSyncedToday("edu")
                        refreshEduCenterUiFromPrefs()
                        renderTodayTab()
                        extractEduInfoIfReady(url, retryCount + 1)
                    }
                    clean.startsWith("QUIZ_DONE:") -> {
                        eduExamQuizCache = clean.removePrefix("QUIZ_DONE:").replace("\\n", "\n")
                        val combined = (if (eduExamFormalCache.isNotEmpty()) "【考试安排查询】\n$eduExamFormalCache\n\n" else "") +
                            "【随堂考试查询】\n$eduExamQuizCache"
                        EduBridge().onEduExtraData("exam", combined)
                    }
                }
            }
        }, 1250)
    }

    // ==================== 阳光晨跑 & 课外活动原生页 ====================

    private fun openMorningRunNativePage(autoSync: Boolean) {
        if (!ensureMorningRunManualLogin()) return
        showCampusSubPage(3)
        if (binding.bottomNav.selectedItemId != R.id.nav_campus) {
            preserveCampusSubPageOnce = true
            binding.bottomNav.selectedItemId = R.id.nav_campus
        }
        refreshMorningRunUiFromPrefs()
        val hasSaved = prefs.getString("run_today_status", "").orEmpty().isNotEmpty()
        if (autoSync || (!isSyncedToday("morning_run") && !hasSaved)) {
            syncMorningRunHeadless(force = false)
        }
    }

    private fun showMorningRunRowDetail(title: String, primary: String, extra: String) {
        if (primary.isBlank() && extra.isBlank()) {
            Toast.makeText(this, "暂无缓存数据，正在后台同步官网...", Toast.LENGTH_SHORT).show()
            syncMorningRunHeadless(force = true)
            return
        }
        val rawAll = buildString {
            if (primary.isNotBlank()) append(primary)
            if (extra.isNotBlank()) {
                if (isNotEmpty()) append("\n")
                append(extra)
            }
        }
        val density = resources.displayMetrics.density
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        // 按日期 yyyy-MM-dd 拆分成「一天一个气泡」的独立圆角卡片
        val dateRegex = Regex("""(\d{4}-\d{2}-\d{2})([\s\S]*?)(?=\d{4}-\d{2}-\d{2}|$)""")
        val matches = dateRegex.findAll(rawAll).toList()
        if (matches.isNotEmpty() && (title.contains("历史") || matches.size >= 2)) {
            val summaryText = buildHistoryCountSummary(rawAll).replace("（点此查看历史明细）", "").ifEmpty {
                "共同步 ${matches.size} 天打卡记录"
            }
            val sumBubble = TextView(this).apply {
                text = summaryText
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#166534"))
                setPadding((14 * density).toInt(), (10 * density).toInt(), (14 * density).toInt(), (10 * density).toInt())
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#DCFCE7"))
                    cornerRadius = 14f * density
                    setStroke((1 * density).toInt(), Color.parseColor("#86EFAC"))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (10 * density).toInt() }
            }
            wrap.addView(sumBubble)

            matches.forEach { m ->
                val dateStr = m.groupValues[1]
                var detailStr = m.groupValues[2].trim()
                val isSuccess = detailStr.contains("成功") || detailStr.contains("合格")
                val statusLabel = when {
                    detailStr.contains("成功") -> "✓ 成功"
                    detailStr.contains("合格") -> "✓ 合格"
                    detailStr.contains("失败") || detailStr.contains("缺") -> "未成功"
                    else -> "已记录"
                }
                detailStr = detailStr
                    .replace(Regex("""\s*(成功|合格|未签到|失败)\s*$"""), "")
                    .replace(Regex("""\s+"""), " ")
                    .replace("第二次刷脸", "\n第二次刷脸")
                    .replace("移动 ", "\n移动 ")
                    .trim()

                val dayBubble = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    val p = (12 * density).toInt()
                    setPadding(p, (10 * density).toInt(), p, (10 * density).toInt())
                    background = GradientDrawable().apply {
                        setColor(ContextCompat.getColor(this@MainActivity, R.color.bg_surface))
                        cornerRadius = 16f * density
                        setStroke(
                            (1 * density).toInt(),
                            if (isSuccess) Color.parseColor("#BBF7D0") else ContextCompat.getColor(this@MainActivity, R.color.card_stroke)
                        )
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = (8 * density).toInt() }
                }
                val topRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                val tvDate = TextView(this).apply {
                    text = dateStr
                    textSize = 14.5f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_main))
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                val tvTag = TextView(this).apply {
                    text = statusLabel
                    textSize = 11.5f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(if (isSuccess) Color.parseColor("#15803D") else Color.parseColor("#B45309"))
                    setPadding((8 * density).toInt(), (3 * density).toInt(), (8 * density).toInt(), (3 * density).toInt())
                    background = GradientDrawable().apply {
                        setColor(if (isSuccess) Color.parseColor("#DCFCE7") else Color.parseColor("#FEF3C7"))
                        cornerRadius = 10f * density
                    }
                }
                topRow.addView(tvDate)
                topRow.addView(tvTag)
                dayBubble.addView(topRow)

                if (detailStr.isNotEmpty()) {
                    dayBubble.addView(TextView(this).apply {
                        text = detailStr
                        textSize = 12.5f
                        setLineSpacing(4f, 1.18f)
                        setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_sub))
                        setPadding(0, (5 * density).toInt(), 0, 0)
                    })
                }
                wrap.addView(dayBubble)
            }
            buildRoundedDialog(
                title = title,
                body = wrap,
                posText = "重新同步",
                negText = "关闭",
                wrapScroll = true
            ) {
                syncMorningRunHeadless(force = true)
            }
        } else {
            showRoundedMessageDialog(
                title = title,
                message = rawAll,
                posText = "重新同步",
                negText = "关闭"
            ) {
                syncMorningRunHeadless(force = true)
            }
        }
    }

    private fun applyRequireBoxStyle(
        box: LinearLayout,
        titleView: TextView,
        subView: TextView,
        tagView: TextView,
        state: String,
        yesSub: String,
        noSub: String,
        waitSub: String
    ) {
        val density = resources.displayMetrics.density
        val shape = GradientDrawable().apply { cornerRadius = 18f * density }
        when (state) {
            "yes" -> {
                shape.setColor(android.graphics.Color.parseColor("#DCFCE7"))
                shape.setStroke((1.5f * density).toInt(), android.graphics.Color.parseColor("#16A34A"))
                titleView.setTextColor(android.graphics.Color.parseColor("#14532D"))
                subView.text = yesSub
                subView.setTextColor(android.graphics.Color.parseColor("#15803D"))
                tagView.text = "✓ 已要求"
                tagView.setTextColor(android.graphics.Color.parseColor("#15803D"))
            }
            "no" -> {
                shape.setColor(android.graphics.Color.parseColor("#F1F5F9"))
                shape.setStroke((1f * density).toInt(), android.graphics.Color.parseColor("#CBD5E1"))
                titleView.setTextColor(android.graphics.Color.parseColor("#475569"))
                subView.text = noSub
                subView.setTextColor(android.graphics.Color.parseColor("#64748B"))
                tagView.text = "免参与"
                tagView.setTextColor(android.graphics.Color.parseColor("#64748B"))
            }
            else -> {
                shape.setColor(ContextCompat.getColor(this, R.color.card_bg))
                shape.setStroke((1f * density).toInt(), ContextCompat.getColor(this, R.color.card_stroke))
                titleView.setTextColor(ContextCompat.getColor(this, R.color.text_main))
                subView.text = waitSub
                subView.setTextColor(ContextCompat.getColor(this, R.color.text_sub))
                tagView.text = "待检测"
                tagView.setTextColor(ContextCompat.getColor(this, R.color.primary))
            }
        }
        box.background = shape
    }

    private fun refreshMorningRunUiFromPrefs() {
        val msg = prefs.getString("run_status_msg", "").orEmpty()
        val runToday = prefs.getString("run_today_status", "").orEmpty()
        val runReq = prefs.getString("run_req_text", "").orEmpty()
        val needRun = prefs.getString("run_need_flag", "").orEmpty()
        val recs = prefs.getString("run_records_text", "").orEmpty()
        val runHistSum = prefs.getString("run_history_summary", "").orEmpty()

        val actToday = prefs.getString("act_today_status", "").orEmpty()
        val actReq = prefs.getString("act_req_text", "").orEmpty()
        val needAct = prefs.getString("act_need_flag", "").orEmpty()
        val actRecs = prefs.getString("activity_records_text", "").orEmpty()
        val actHistSum = prefs.getString("act_history_summary", "").orEmpty()

        val computedRunSum = runHistSum.ifEmpty { buildHistoryCountSummary(recs) }
        val computedActSum = actHistSum.ifEmpty { buildHistoryCountSummary(actRecs) }

        binding.tvRunStatusBadge.text = if (msg.isNotEmpty()) msg else "当天只自动同步一次 · 点右上可手动刷新"
        binding.tvRunTodaySub.text = runToday.ifEmpty { "是否成功 · 几点到几点（点击查看）" }
        binding.tvRunRecordsList.text = computedRunSum.ifEmpty {
            if (recs.isNotEmpty()) "已同步晨跑记录 · 点击查看历史明细" else "成功 -- 次 · 还差 -- 次"
        }
        binding.tvRunReqSub.text = runReq.ifEmpty { "这学期要不要跑 · 点此查看" }
        applyRequireBoxStyle(
            binding.boxRunHeader, binding.tvRunHeaderTitle, binding.tvRunRequireBadge, binding.tvRunHeaderStateTag,
            needRun, "你需要晨跑", "无需晨跑", "点击右上「同步数据」检测是否需要晨跑"
        )

        binding.tvActTodaySub.text = actToday.ifEmpty { "是否成功 · 几点到几点（点击查看）" }
        binding.tvActivityRecordsList.text = computedActSum.ifEmpty {
            if (actRecs.isNotEmpty()) "已同步课外活动记录 · 点击查看历史明细" else "成功 -- 次 · 还差 -- 次"
        }
        binding.tvActReqSub.text = actReq.ifEmpty { "这学期要不要参加课外活动" }
        applyRequireBoxStyle(
            binding.boxActHeader, binding.tvActHeaderTitle, binding.tvActRequireBadge, binding.tvActHeaderStateTag,
            needAct, "需要课外活动", "无需课外活动", "点击右上「同步数据」检测是否需要课外活动"
        )
        val runLeft = extractRemainingExerciseCount(runHistSum, recs, runReq)
        val actLeft = extractRemainingExerciseCount(actHistSum, actRecs, actReq)
        updateCampusHubExerciseRow(
            rowView = binding.rowCampusHubRunStatus,
            titleView = binding.tvHubRunTitle,
            baseTitle = "当日晨跑",
            finishedTitle = "已完成本学期晨跑",
            remainingCount = runLeft,
            recordsRaw = recs,
            summaryView = binding.tvHubRunSummary,
            badgeView = binding.tvHubRunBadge,
            todayRaw = runToday,
            needFlag = needRun,
            emptyHint = "点击右上「刷新」同步当日晨跑状态"
        )
        updateCampusHubExerciseRow(
            rowView = binding.rowCampusHubActStatus,
            titleView = binding.tvHubActTitle,
            baseTitle = "当日课外活动",
            finishedTitle = "已完成本学期课外活动",
            remainingCount = actLeft,
            recordsRaw = actRecs,
            summaryView = binding.tvHubActSummary,
            badgeView = binding.tvHubActBadge,
            todayRaw = actToday,
            needFlag = needAct,
            emptyHint = "点击右上「刷新」同步当日课外活动状态"
        )
    }

    private fun extractRemainingExerciseCount(vararg texts: String): Int? {
        val leftRegex = Regex("""(?:距离打卡完成还有|距离完成还有|还差|剩余)[：:\s]*(\d+)\s*次?""")
        for (raw in texts) {
            if (raw.isBlank()) continue
            val m = leftRegex.find(raw)
            if (m != null) {
                return m.groupValues[1].toIntOrNull()
            }
        }
        return null
    }

    private fun updateCampusHubExerciseRow(
        rowView: LinearLayout,
        titleView: TextView,
        baseTitle: String,
        finishedTitle: String,
        remainingCount: Int?,
        recordsRaw: String,
        summaryView: TextView,
        badgeView: TextView,
        todayRaw: String,
        needFlag: String,
        emptyHint: String
    ) {
        val density = resources.displayMetrics.density
        val firstLine = todayRaw.lines().firstOrNull()?.trim().orEmpty()
        val isSuccess = todayRaw.contains("成功") || todayRaw.contains("合格") ||
            (todayRaw.contains("已签到") && !todayRaw.contains("未签到"))
        val hasTodayState = todayRaw.isNotEmpty() && !todayRaw.contains("暂未同步")

        val todayStr = todayTag()
        val todayInHistory = recordsRaw.contains(todayStr) &&
            recordsRaw.substringAfter(todayStr).take(90).let { it.contains("成功") || it.contains("合格") }
        val effectiveLeft = when {
            remainingCount == null -> null
            isSuccess && !todayInHistory -> (remainingCount - 1).coerceAtLeast(0)
            else -> remainingCount
        }

        val isTermCompleted = effectiveLeft == 0
        if (isTermCompleted) {
            titleView.text = finishedTitle
            titleView.setTextColor(Color.parseColor("#14532D"))
            rowView.background = GradientDrawable().apply {
                setColor(Color.parseColor("#DCFCE7"))
                setStroke((1.5f * density).toInt(), Color.parseColor("#16A34A"))
                cornerRadius = 14f * density
            }
            summaryView.setTextColor(Color.parseColor("#15803D"))
            summaryView.text = if (isSuccess) firstLine.ifEmpty { "今日已完成签到" } else "本学期目标次数已全部完成"
            if (isSuccess) {
                badgeView.visibility = View.VISIBLE
                badgeView.text = "✓ 已成功"
                badgeView.setTextColor(Color.parseColor("#15803D"))
                badgeView.background = GradientDrawable().apply {
                    setColor(Color.parseColor("#BBF7D0"))
                    cornerRadius = 10f * density
                }
            } else {
                badgeView.visibility = View.GONE
            }
            return
        }

        rowView.background = ContextCompat.getDrawable(this, R.drawable.bg_pill)
        titleView.setTextColor(ContextCompat.getColor(this, R.color.text_main))
        summaryView.setTextColor(ContextCompat.getColor(this, R.color.text_sub))
        titleView.text = if (effectiveLeft != null) "$baseTitle · 还剩 ${effectiveLeft} 次" else baseTitle
        badgeView.visibility = View.VISIBLE

        val label: String
        val bgColor: String
        val fgColor: String
        when {
            isSuccess -> {
                label = "✓ 已成功"
                bgColor = "#DCFCE7"
                fgColor = "#15803D"
                summaryView.text = firstLine.ifEmpty { "今日已完成签到" }
            }
            needFlag == "no" -> {
                label = "免参与"
                bgColor = "#E2E8F0"
                fgColor = "#475569"
                summaryView.text = firstLine.ifEmpty { "本学期无需参与" }
            }
            hasTodayState -> {
                label = "未成功"
                bgColor = "#FEF3C7"
                fgColor = "#B45309"
                summaryView.text = firstLine
            }
            else -> {
                label = "待同步"
                bgColor = "#EEF2FF"
                fgColor = "#4F46E5"
                summaryView.text = emptyHint
            }
        }
        badgeView.text = label
        badgeView.setTextColor(Color.parseColor(fgColor))
        badgeView.background = GradientDrawable().apply {
            setColor(Color.parseColor(bgColor))
            cornerRadius = 10f * density
        }
    }

    private fun buildHistoryCountSummary(raw: String): String {
        if (raw.isBlank()) return ""
        val ok = Regex("""(?:目前打卡成功|打卡成功|有效次数|成功)[：:\s]*(\d+)\s*次?""").find(raw)?.groupValues?.getOrNull(1)
        val left = Regex("""(?:距离打卡完成还有|距离完成还有|还差|剩余)[：:\s]*(\d+)\s*次?""").find(raw)?.groupValues?.getOrNull(1)
        return when {
            ok != null && left != null -> "成功 ${ok} 次 · 还差 ${left} 次（点此查看历史明细）"
            ok != null -> "成功 ${ok} 次（点此查看历史明细）"
            else -> ""
        }
    }

    private fun syncMorningRunHeadless(force: Boolean) {
        if (!ensureMorningRunManualLogin()) return
        morningRunAuthRetried = false
        if (!force && isSyncedToday("morning_run") && prefs.getString("run_req_text", "").orEmpty().isNotEmpty()
            && !prefs.getString("run_req_text", "").orEmpty().contains("学生首页")
        ) {
            refreshMorningRunUiFromPrefs()
            return
        }
        morningRunAutoSync = true
        binding.tvRunStatusBadge.text = "正在同步阳光晨跑与课外活动实时数据..."
        Toast.makeText(this, "正在同步阳光晨跑与课外活动数据...", Toast.LENGTH_SHORT).show()
        val savedRunUrl = prefs.getString("url_morning_run", "").orEmpty()
        thread {
            try {
                val res = PortalApiClient.fetchMorningRunNative(savedRunUrl)
                appendDebugTrace("HygxyRun", "native => needAuth=${res.needAuth} ${res.debugNote}")
                if (!res.needAuth) {
                    runOnUiThread {
                        morningRunAutoSync = false
                        val nowStr = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
                        prefs.edit()
                            .putString("run_status_msg", "已同步官方实时数据 · $nowStr")
                            .putString("run_today_status", res.runToday)
                            .putString("run_req_text", res.runReq)
                            .putString("run_need_flag", res.needRun)
                            .putString("run_history_summary", res.runHistSummary)
                            .putString("run_records_text", res.runRecordsText)
                            .putString("act_today_status", res.actToday)
                            .putString("act_req_text", res.actReq)
                            .putString("act_need_flag", res.needAct)
                            .putString("act_history_summary", res.actHistSummary)
                            .putString("activity_records_text", res.actRecordsText)
                            .apply()
                        markSyncedToday("morning_run")
                        refreshMorningRunUiFromPrefs()
                        releaseHeadlessWebViews()
                        Toast.makeText(this@MainActivity, "阳光晨跑与课外活动已同步", Toast.LENGTH_SHORT).show()
                    }
                    return@thread
                }
            } catch (e: Exception) {
                appendDebugTrace("HygxyRun", "native err=${e.message}")
            }
            runOnUiThread {
                activateHeadlessWeb(isCampus = false)
                val isWebVpnRun = savedRunUrl.startsWith("https://vpn.hau.edu.cn/") && savedRunUrl.contains("caslogin", ignoreCase = true)
                if (isWebVpnRun) {
                    pendingPortalClickText = null
                    binding.webPortal.loadUrl(savedRunUrl)
                } else {
                    pendingPortalClickText = "阳光晨跑"
                    binding.webPortal.loadUrl(PORTAL_URL)
                }
            }
        }
    }

    private fun extractMorningRunIfReady(url: String) {
        if (!url.contains("msign", ignoreCase = true) && !url.contains("caslogin", ignoreCase = true) && !morningRunAutoSync) return
        val js = """
            (function(){
              var txt = (document.body && document.body.innerText) || '';
              var curUrl = location.href || '';
              if (curUrl.indexOf('ServiceCenter') !== -1 || txt.indexOf('全部主管部门') !== -1) return;
              if (curUrl.indexOf('cas/login') !== -1 || curUrl.indexOf('sso/login') !== -1) return;
              var isRunMenu = txt.indexOf('当日签到') !== -1 && (txt.indexOf('历史签到') !== -1 || txt.indexOf('签到要求') !== -1);
              if (!isRunMenu && curUrl.indexOf('msign') === -1 && txt.indexOf('有效次数') === -1) return;
              // 在 msign 主菜单页并发同源 fetch 抓取 晨跑 与 课外活动 对应的 当日签到 / 历史签到 / 签到要求 子页内容
              function readSub(href) {
                return fetch(href, {credentials: 'include'}).then(function(r){ return r.arrayBuffer(); }).then(function(buf){
                  var htmlUtf = new TextDecoder('utf-8', {fatal:false}).decode(buf);
                  var html = (/gb2312|gbk/i.test(htmlUtf) || htmlUtf.indexOf('\uFFFD') !== -1)
                    ? new TextDecoder('gbk', {fatal:false}).decode(buf) : htmlUtf;
                  var doc = new DOMParser().parseFromString(html, 'text/html');
                  return (doc.body && doc.body.innerText ? doc.body.innerText : '').replace(/\s+/g, ' ').trim();
                }).catch(function(){ return ''; });
              }
              var anchors = Array.from(document.querySelectorAll('a[href], [onclick]'));
              var linkItems = anchors.map(function(a){
                var oc = a.getAttribute('onclick') || '';
                var m = oc.match(/['"]([^'"]*\.asp[^'"]*)['"]/i);
                var href = a.href && !a.href.startsWith('javascript') ? a.href : (m ? new URL(m[1], location.href).href : '');
                return { text: (a.innerText || '').trim().replace(/\s+/g,' '), href: href };
              }).filter(function(x){ return x.href && x.href.indexOf('caslogin') === -1; });

              if (isRunMenu && linkItems.length > 0 && !window.__hygxyRunFetched) {
                window.__hygxyRunFetched = true;
                var runLinks = [], actLinks = [], allMatched = [];
                var sec = 'run';
                Array.from(document.querySelectorAll('*')).forEach(function(el){
                  var tag = (el.tagName || '').toLowerCase();
                  var tShort = (el.innerText || '').trim().replace(/\s+/g, '');
                  if (el.children && el.children.length === 0 && tShort.length <= 16) {
                    if (tShort.indexOf('课外活动') !== -1) sec = 'act';
                    else if (tShort === '晨跑') sec = 'run';
                  }
                  if (el.matches && el.matches('a[href], [onclick]')) {
                    var oc = el.getAttribute('onclick') || '';
                    var m = oc.match(/['"]([^'"]*\.asp[^'"]*)['"]/i);
                    var href = el.href && !el.href.startsWith('javascript') ? el.href : (m ? new URL(m[1], location.href).href : '');
                    var t = (el.innerText || '').trim().replace(/\s+/g,' ');
                    if (href && (t.indexOf('当日') !== -1 || t.indexOf('历史') !== -1 || t.indexOf('要求') !== -1)) {
                      var item = {t:t, href:href};
                      allMatched.push(item);
                      if (sec === 'act') actLinks.push(item);
                      else runLinks.push(item);
                    }
                  }
                });
                // 若课外活动组因 DOM 结构未被标题切换，而总数 >= 4，则按顺序前 3 个给晨跑，后半给课外活动
                if (actLinks.length === 0 && allMatched.length >= 4) {
                  runLinks = allMatched.slice(0, 3);
                  actLinks = allMatched.slice(3);
                }
                Promise.all([
                  Promise.all(runLinks.map(function(x){ return readSub(x.href).then(function(s){ return {t:x.t, s:s}; }); })),
                  Promise.all(actLinks.map(function(x){ return readSub(x.href).then(function(s){ return {t:x.t, s:s}; }); }))
                ]).then(function(pair){
                  var rArr = pair[0], aArr = pair[1];
                  var rToday = (rArr.find(function(x){return x.t.indexOf('当日')!==-1;}) || {}).s || '';
                  var rHist = (rArr.find(function(x){return x.t.indexOf('历史')!==-1;}) || {}).s || '';
                  var rReq = (rArr.find(function(x){return x.t.indexOf('要求')!==-1;}) || {}).s || '';
                  var aToday = (aArr.find(function(x){return x.t.indexOf('当日')!==-1;}) || {}).s || '';
                  var aHist = (aArr.find(function(x){return x.t.indexOf('历史')!==-1;}) || {}).s || '';
                  var aReq = (aArr.find(function(x){return x.t.indexOf('要求')!==-1;}) || {}).s || '';
                  var fmtToday = function(raw, emptyTip) {
                    if (!raw) return emptyTip;
                    var okM = raw.match(/(成功|合格|已签到|未签到|未刷|失败|缺勤)/);
                    var tm = raw.match(/(\d{1,2}[:：]\d{2}(?::\d{2})?)/g);
                    var range = (tm && tm.length >= 2) ? (tm[0] + ' ~ ' + tm[1]) : (tm && tm.length === 1 ? tm[0] : '');
                    var res = (okM ? okM[1] : '已记录') + (range ? (' · ' + range) : '');
                    return res + '\n' + raw.slice(0, 80);
                  };
                  var fmtHistCount = function(raw) {
                    if (!raw) return '';
                    var ok = raw.match(/(?:目前打卡成功|打卡成功|有效次数|成功)[：:\s]*(\d+)/);
                    var left = raw.match(/(?:距离打卡完成还有|距离完成还有|还差|剩余)[：:\s]*(\d+)/);
                    if (ok && left) return '成功 ' + ok[1] + ' 次 · 还差 ' + left[1] + ' 次（点击查看详情）';
                    if (ok) return '成功 ' + ok[1] + ' 次（点击查看详情）';
                    return '';
                  };
                  var needRun = /不需要|免跑|无需/.test(rReq) ? 'no' : (rReq.length > 2 || /距离.*还有[：:\s]*[1-9]\d*/.test(rHist) ? 'yes' : '');
                  var needAct = /不需要|免|无需/.test(aReq) ? 'no' : (aReq.length > 2 || /距离.*还有[：:\s]*[1-9]\d*/.test(aHist) ? 'yes' : '');
                  HygxyEduBridge.onMorningRunData(JSON.stringify({
                    url: location.href,
                    statusMsg: '已同步官方实时数据 · ' + new Date().toLocaleTimeString(),
                    runToday: fmtToday(rToday, '今日暂无刷卡记录'),
                    runReq: rReq || (needRun === 'yes' ? '需要完成本学期晨跑次数要求' : '已检测签到要求'),
                    needRun: needRun,
                    runHistorySummary: fmtHistCount(rHist),
                    recordsText: rHist || rToday || '暂无历史记录',
                    actToday: fmtToday(aToday, '今日暂无课外活动记录'),
                    actReq: aReq || (needAct === 'yes' ? '需要完成本学期课外活动次数要求' : '已检测课外活动要求'),
                    needAct: needAct,
                    actHistorySummary: fmtHistCount(aHist),
                    activityText: aHist || aToday || '暂无课外活动历史记录'
                  }));
                });
                return;
              }

              // 若直接落在了某个单页（非菜单首页），也兼容解析并回传
              if (!isRunMenu) {
                var needRun2 = /不需要|免跑/.test(txt) ? 'no' : (/需要晨跑|达标|次数/.test(txt) ? 'yes' : '');
                var needAct2 = /不需要课外|免参加/.test(txt) ? 'no' : (/课外活动/.test(txt) ? 'yes' : '');
                HygxyEduBridge.onMorningRunData(JSON.stringify({
                  url: location.href,
                  statusMsg: '已同步 · ' + new Date().toLocaleTimeString(),
                  runToday: txt.replace(/\s+/g, ' ').slice(0, 120),
                  runReq: txt.replace(/\s+/g, ' ').slice(0, 120),
                  needRun: needRun2,
                  needAct: needAct2,
                  recordsText: txt.slice(0, 400),
                  activityText: ''
                }));
              }
            })();
        """.trimIndent()
        binding.webPortal.postDelayed({
            binding.webPortal.evaluateJavascript(js, null)
        }, 1000)
    }

    private fun showEcardRechargeDialog() {
        val density = resources.displayMetrics.density
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val tip = TextView(this).apply {
            text = "选择校园卡充值金额，将为您匹配官方一卡通支付通道："
            textSize = 12.5f
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_sub))
            setPadding(0, 0, 0, (10 * density).toInt())
        }
        val etAmt = styledEditText("输入充值金额（元，例如 50）", "50", isNumber = true)
        val chipRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, (2 * density).toInt(), 0, (10 * density).toInt())
        }
        listOf("20", "50", "100", "200").forEachIndexed { i, amt ->
            val btn = TextView(this).apply {
                text = "${amt}元"
                textSize = 12.5f
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_main))
                background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_pill)
                setPadding(0, (9 * density).toInt(), 0, (9 * density).toInt())
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (i < 3) marginEnd = (6 * density).toInt()
                }
                setOnClickListener { etAmt.setText(amt) }
            }
            chipRow.addView(btn)
        }
        wrap.addView(tip); wrap.addView(chipRow); wrap.addView(etAmt)

        buildRoundedDialog("校园卡在线充值", wrap, "立即充值（默认微信支付）") {
            val amt = etAmt.text.toString().trim().ifEmpty { "50" }
            pendingEcardRechargeAmt = amt
            Toast.makeText(this, "正在对接官方一卡通充值(${amt}元)...", Toast.LENGTH_SHORT).show()
            openPortalSmartService("url_ecard_recharge", "校园卡充值", PortalApiClient.URL_ECARD_HOME, ecardSubText = "校园卡充值")
        }
    }

    private fun injectEcardRechargeHookIfNeeded(url: String) {
        if (!url.contains("ecard", ignoreCase = true) && !url.contains("host/open", ignoreCase = true)) return
        val amt = pendingEcardRechargeAmt ?: ""
        val js = """
            (function(){
              try {
                HygxyEduBridge.onEcardProbe('PAGE', location.href + ' | ' + ((document.body&&document.body.innerText)||'').replace(/\s+/g,' ').slice(0,260));
                if (!window.__hygxyEcardHooked) {
                  window.__hygxyEcardHooked = true;
                  var oOpen = XMLHttpRequest.prototype.open;
                  var oSend = XMLHttpRequest.prototype.send;
                  XMLHttpRequest.prototype.open = function(m, u){ this.__u = u; return oOpen.apply(this, arguments); };
                  XMLHttpRequest.prototype.send = function(b){
                    var self = this;
                    this.addEventListener('load', function(){
                      try {
                        HygxyEduBridge.onEcardProbe('XHR', (self.__u||'') + ' body=' + String(b||'').slice(0,180) + ' resp=' + String(self.responseText||'').slice(0,260));
                      } catch(e){}
                    });
                    return oSend.apply(this, arguments);
                  };
                }
                var amt = ${JSONObject.quote(amt)};
                if (amt) {
                  var inp = document.querySelector('input[type="number"], input[placeholder*="金额"], input[placeholder*="充值"]');
                  if (inp) {
                    var setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
                    setter.call(inp, amt);
                    inp.dispatchEvent(new Event('input', {bubbles:true}));
                    inp.dispatchEvent(new Event('change', {bubbles:true}));
                  }
                }
              } catch(e){}
            })();
        """.trimIndent()
        binding.webPortal.evaluateJavascript(js, null)
    }

    /**
     * 双引擎电费（优先直连 SlApiClient 秒查/秒下订单，Session 失效时自动由全屏尺寸无头 webCampus 登录补血后继续下单）。
     */
    private fun startElecAutomation(autoPay: Boolean) {
        val bldg = binding.etBuildingNo.text?.toString()?.trim().orEmpty()
        val roomPart = binding.etAccountNo.text?.toString()?.trim().orEmpty()
        val fullRoom = buildFullRoomNo(bldg, roomPart)
        if (fullRoom.isEmpty()) {
            Toast.makeText(this, "请先填写宿舍楼号和宿舍号（如 36 和 212）", Toast.LENGTH_SHORT).show()
            showElecAccountSetupDialog(afterSaveStartAuto = true)
            return
        }
        val effectiveBldg = bldg.ifEmpty {
            if (fullRoom.length >= 4) fullRoom.dropLast(3) else ""
        }
        val amt = binding.etAmount.text?.toString()?.trim().orEmpty().ifEmpty { "50" }
        prefs.edit()
            .putString("saved_elec_campus", selectedElecCampus)
            .putString("saved_buildingNo", bldg)
            .putString("saved_accountNo", roomPart)
            .apply()

        val acc = AccountManager.getActiveAccount(this)
        val hasCreds = !acc?.campusUser.isNullOrBlank() && !acc?.campusPass.isNullOrBlank()
        val sessTok = prefs.getString("sessionToken", "").orEmpty()
        val cookie = CookieManager.getInstance().getCookie(SlApiClient.BASE_URL)
            ?.ifEmpty { prefs.getString("campusCookie", "").orEmpty() }
            ?: prefs.getString("campusCookie", "").orEmpty()
        if (!hasCreds && sessTok.isEmpty()) {
            Toast.makeText(this, "请先填一下电费充值账号密码与宿舍信息", Toast.LENGTH_SHORT).show()
            showElecAccountSetupDialog(afterSaveStartAuto = true)
            return
        }

        elecAutoActive = true
        elecAutoPay = autoPay
        elecAutoAmount = amt
        elecAutoFullRoom = fullRoom
        elecAutoTargetKeywords = resolveTargetElecKeywords(selectedElecCampus, effectiveBldg)
        elecAutoTargetMerId = resolveTargetElecMerId(selectedElecCampus, effectiveBldg)
        elecAutoStepDeadlineMs = System.currentTimeMillis() + 30000L

        binding.tvHeroRoom.text = "$fullRoom 宿舍"
        binding.tvHeroElecPower.text = if (autoPay) "下单中..." else "查询中..."
        binding.tvElecMatchedTip.text = if (autoPay) {
            "正在加载微信收银台... 第一次使用等待时间较长，请耐心稍候"
        } else {
            "正在极速连接电费通道「${elecAutoTargetKeywords.joinToString("/")}」(${fullRoom})..."
        }
        if (autoPay) {
            showElecPayLoadingDialog()
        }
        android.util.Log.i("HygxyElec", "start autoPay=$autoPay merId=$elecAutoTargetMerId room=$fullRoom amt=$amt hasSess=${sessTok.isNotEmpty()}")

        if (sessTok.isNotEmpty()) {
            val mid = prefs.getString("merchantId", "115263").orEmpty().ifEmpty { "115263" }
            val uid = prefs.getString("userInfoId", "").orEmpty()
            val sid = prefs.getString("siteId", "4611").orEmpty().ifEmpty { "4611" }
            thread {
                try {
                    // 若同一界面刚查过电量，直接复用缓存的设备信息立即下单，无需重复回首页或重复查电量
                    val det = if (autoPay && lastDeviceInfo != null && prefs.getString("saved_rechMerMapId", "") == elecAutoTargetMerId) {
                        SlApiClient.ElectricityDetail(
                            remainPower = prefs.getString("saved_power", "").orEmpty(),
                            remainBalance = prefs.getString("saved_balance", "").orEmpty(),
                            remainSubsidy = "",
                            buildingInfo = "",
                            deviceInfoJson = lastDeviceInfo,
                            dataJson = null,
                            rawResp = JSONObject().put("code", "30300000")
                        )
                    } else {
                        SlApiClient.fetchRechargeDetail(sessTok, cookie, mid, uid, elecAutoTargetMerId, fullRoom)
                    }
                    val code = det.rawResp.optString("code")
                    appendDebugTrace("HygxyElec", "API detail code=$code power=${det.remainPower} autoPay=$autoPay")
                    if (code == "30300000" && (det.remainPower.isNotEmpty() || det.deviceInfoJson != null)) {
                        if (det.deviceInfoJson != null) lastDeviceInfo = det.deviceInfoJson
                        runOnUiThread {
                            if (det.remainPower.isNotEmpty()) {
                                prefs.edit()
                                    .putString("saved_power", det.remainPower)
                                    .putString("saved_balance", det.remainBalance)
                                    .putString("saved_rechMerMapId", elecAutoTargetMerId)
                                    .apply()
                            }
                            refreshSessionStatusUi()
                            binding.tvElecMatchedTip.text = "直连同步成功：剩余电量 ${det.remainPower}" +
                                if (det.remainBalance.isNotEmpty()) " · 当前余额 ${det.remainBalance}" else ""
                        }
                        if (!autoPay) {
                            runOnUiThread {
                                elecAutoActive = false
                                markSyncedToday("elec")
                                releaseHeadlessWebViews()
                                Toast.makeText(this, "实时电量已刷新：${det.remainPower}", Toast.LENGTH_SHORT).show()
                            }
                            return@thread
                        }
                        // autoPay == true：完全按 vender.js 官方链路 4 步直连下单，拿 codeUrl 直接打开内置微信收银台（无需重走首页！）
                        val receiveUrl = "${SlApiClient.BASE_URL}/#/OrderResultPage"
                        val chk = SlApiClient.checkRechargeOrder(
                            sessTok, cookie, mid, uid, sid, elecAutoTargetMerId, fullRoom, amt, receiveUrl, det
                        )
                        appendDebugTrace("HygxyElec", "API toCheckPayRecharge => ${chk.optString("code")}:${chk.optString("type")} ${chk.optString("message")}")
                        var target = SlApiClient.extractPayTarget(chk)
                        if (target.first == null && target.second == null && chk.optString("type") == "S") {
                            val showResp = SlApiClient.showPayRecharge(
                                sessTok, cookie, mid, uid, sid, elecAutoTargetMerId, fullRoom, amt, det
                            )
                            appendDebugTrace("HygxyElec", "API toShowPayRecharge => ${showResp.optString("code")}:${showResp.optString("type")} ${showResp.optString("message")}")
                            if (showResp.optString("type") == "S") {
                                val payResp = SlApiClient.createRechargeOrder(sessTok, cookie, showResp, receiveUrl)
                                appendDebugTrace("HygxyElec", "API toPayRecharge => ${payResp.optString("code")}:${payResp.optString("type")} ${payResp.toString().take(180)}")
                                target = SlApiClient.extractPayTarget(payResp)
                            }
                        }
                        if (target.first != null || target.second != null) {
                            runOnUiThread {
                                elecAutoActive = false
                                markSyncedToday("elec")
                                releaseHeadlessWebViews()
                                refreshSessionStatusUi()
                                binding.tvElecMatchedTip.text = "订单已生成（${amt}元），正在打开微信收银台..."
                                openCashierDialog(target.first, target.second)
                            }
                            return@thread
                        }
                    }
                } catch (e: Exception) {
                    appendDebugTrace("HygxyElec", "API fast-path err: ${e.message}")
                }
                // API 会话超时或需页面交互：若 webCampus 已停在同界面充值/订单页则原地推进，不再刷新回首页！
                runOnUiThread {
                    if (elecAutoActive) {
                        binding.tvElecMatchedTip.text = "正在自动确认并唤起微信支付..."
                        activateHeadlessWeb(isCampus = true)
                        val curU = binding.webCampus.url.orEmpty()
                        if (!curU.contains("SL321110") && !curU.contains("SL510000") && !curU.contains("OrderConfirm")) {
                            binding.webCampus.loadUrl(CAMPUS_URL)
                        }
                        binding.webCampus.removeCallbacks(elecAutoRunnable)
                        binding.webCampus.postDelayed(elecAutoRunnable, 700)
                    }
                }
            }
        } else {
            activateHeadlessWeb(isCampus = true)
            binding.webCampus.loadUrl(CAMPUS_URL)
            binding.webCampus.removeCallbacks(elecAutoRunnable)
            binding.webCampus.postDelayed(elecAutoRunnable, 1200)
        }
    }

    private fun advanceElecAutomation() {
        binding.webCampus.removeCallbacks(elecAutoRunnable)
        if (!elecAutoActive) return
        if (System.currentTimeMillis() > elecAutoStepDeadlineMs) {
            elecAutoActive = false
            releaseHeadlessWebViews()
            refreshSessionStatusUi()
            binding.tvElecMatchedTip.text = "后台操作超时，请核对电费充值账号密码或宿舍信息后重试"
            Toast.makeText(this, "电费后台同步超时，请检查账号密码或楼号是否正确", Toast.LENGTH_LONG).show()
            return
        }

        val acc = AccountManager.getActiveAccount(this)
        val cu = acc?.campusUser.orEmpty()
        val cp = acc?.campusPass.orEmpty()
        val kwJson = JSONArray(elecAutoTargetKeywords).toString()

        val js = """
            (function(){
              var txt = (document.body && document.body.innerText) || '';
              var url = location.href || '';
              var setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
              function setVal(el, v) {
                if (!el) return;
                setter.call(el, v);
                el.dispatchEvent(new Event('input', {bubbles:true}));
                el.dispatchEvent(new Event('change', {bubbles:true}));
              }
              function isVisible(e) {
                if (!e) return false;
                try {
                  var st = window.getComputedStyle(e);
                  if (st && (st.display === 'none' || st.visibility === 'hidden')) return false;
                } catch(err) {}
                return true;
              }
              function clickByText(words, exactOnly) {
                var all = Array.from(document.querySelectorAll('a, button, div, span, li, p'));
                for (var wi = 0; wi < words.length; wi++) {
                  var w = words[wi];
                  var hit = all.find(function(e){
                    var t = (e.innerText || '').trim().replace(/\s+/g, '');
                    return t === w && isVisible(e);
                  });
                  if (!hit && !exactOnly) {
                    hit = all.find(function(e){
                      var t = (e.innerText || '').trim();
                      return t.indexOf(w) !== -1 && t.length <= 40 && isVisible(e) && e.children.length <= 3;
                    });
                  }
                  if (hit) {
                    try { hit.click(); } catch(err) {}
                    try { hit.dispatchEvent(new MouseEvent('click', {bubbles:true, cancelable:true})); } catch(err) {}
                    try { if (hit.parentElement) hit.parentElement.click(); } catch(err) {}
                    return hit.innerText.trim();
                  }
                }
                return null;
              }

              // 1) 登录页（含 sso.mp.sinojy.cn）：自动勾协议、防 3.5 秒内反复点击并打印页面真实提示
              var uEl = document.getElementById('userName') || document.querySelector('input[placeholder*="手机号"], input[placeholder*="账号"]');
              var pEl = document.getElementById('pwd') || document.querySelector('input[type="password"]');
              if (uEl && pEl) {
                var cu = ${JSONObject.quote(cu)}, cp = ${JSONObject.quote(cp)};
                if (!cu || !cp) return 'NEED_CREDS';
                var nowTs = Date.now();
                if (window.__hygxyLastLoginTs && nowTs - window.__hygxyLastLoginTs < 3500) {
                  return 'STEP_LOGIN_WAIT:' + txt.replace(/\s+/g, ' ').slice(0, 80);
                }
                window.__hygxyLastLoginTs = nowTs;
                if (uEl.value !== cu) setVal(uEl, cu);
                if (pEl.value !== cp) setVal(pEl, cp);
                var toastTxt = '';
                try {
                  var els = document.querySelectorAll('.am-toast-text, .ant-message, .ant-message-notice, [role="alert"], .error-tip, .err-msg');
                  for (var ei = 0; ei < els.length; ei++) {
                    var et = (els[ei].innerText || '').trim();
                    if (et) toastTxt += ' ' + et;
                  }
                } catch(e) {}
                var errMatch = (toastTxt + ' ' + txt).match(/(密码错误|密码不正确|密码有误|手机号或密码[^。\n]{0,16}|账号或密码[^。\n]{0,16}|用户名或密码[^。\n]{0,16}|账号不存在|用户不存在|登录失败[^。\n]{0,16})/);
                if (window.__hygxyLastLoginTs && errMatch) {
                  return 'LOGIN_ERR:' + errMatch[1];
                }
                Array.from(document.querySelectorAll('input[type="checkbox"], .ant-checkbox-input, .am-checkbox-input')).forEach(function(cb){
                  try { if (!cb.checked) cb.click(); } catch(e) {}
                });
                var loginBtn = Array.from(document.querySelectorAll('button, [class*="login"], [class*="btn"], a, div')).find(function(b){
                  var bt = (b.innerText || b.value || '').trim().replace(/\s+/g, '');
                  var tag = b.tagName ? b.tagName.toLowerCase() : '';
                  return bt === '登录' && (tag === 'button' || (b.className && String(b.className).indexOf('btn') !== -1) || b.children.length === 0);
                });
                if (loginBtn) { try { loginBtn.click(); } catch(e) {} }
                else clickByText(['登录'], true);
                return 'STEP_LOGIN:' + txt.replace(/\s+/g, ' ').slice(0, 90);
              }

              // 2) 确认弹窗（例如 AntD Modal「确认给...充值50元吗？」-> 点「充值 / 确定」）
              var modal = document.querySelector('.am-modal-wrap:not(.am-modal-wrap-hidden), .ant-modal-wrap, [role="dialog"]');
              if (modal && isVisible(modal)) {
                var okBtn = Array.from(modal.querySelectorAll('a, button, div, span')).find(function(b){
                  var bt = (b.innerText || '').trim().replace(/\s+/g, '');
                  return (bt === '充值' || bt === '确定' || bt === '确认') && isVisible(b);
                });
                if (okBtn) {
                  try { okBtn.click(); } catch(e) {}
                  try { okBtn.dispatchEvent(new MouseEvent('click', {bubbles:true, cancelable:true})); } catch(e) {}
                  return 'STEP_MODAL_CONFIRM:' + okBtn.innerText.trim();
                }
              }

              // 3) 订单确认页 (OrderConfirmPage / SL510000)：安装表单/跳转探针，防连点并输出完整页面信息
              if (!window.__hygxyOrderHooked) {
                window.__hygxyOrderHooked = true;
                try {
                  var origSubmit = HTMLFormElement.prototype.submit;
                  HTMLFormElement.prototype.submit = function() {
                    try {
                      if (this.action && this.action.indexOf('pay.sinojy.cn') !== -1) {
                        var qs = new URLSearchParams(new FormData(this)).toString();
                        window.__hygxyPendingPayAction = this.action + (this.action.indexOf('?') === -1 ? '?' : '&') + qs;
                      }
                    } catch(e) {}
                    return origSubmit.apply(this, arguments);
                  };
                } catch(e) {}
              }
              if (window.__hygxyPendingPayAction) {
                var pa = window.__hygxyPendingPayAction;
                window.__hygxyPendingPayAction = null;
                return 'PAY_URL:' + pa;
              }
              if (/确认订单|订单确认|微信支付|支付方式/.test(txt) && /立即支付|确认支付|去支付/.test(txt)) {
                var nowOc = Date.now();
                if (window.__hygxyOrderConfirmTs && nowOc - window.__hygxyOrderConfirmTs < 4500) {
                  return 'STEP_ORDER_WAIT:' + txt.replace(/\s+/g, ' ').slice(0, 95);
                }
                window.__hygxyOrderConfirmTs = nowOc;
                Array.from(document.querySelectorAll('input[type="checkbox"], .am-checkbox-input')).forEach(function(cb){
                  try { if (!cb.checked) cb.click(); } catch(e) {}
                });
                clickByText(['微信支付'], false);
                var payBtns = Array.from(document.querySelectorAll('button, a, div, span')).filter(function(b){
                  var t = (b.innerText || b.value || '').trim().replace(/\s+/g, '');
                  return (t === '立即支付' || t === '确认支付' || t === '去支付') && isVisible(b) && b.children.length <= 2;
                });
                var targetBtn = payBtns.find(function(b){ return b.tagName === 'BUTTON' || (b.className && (String(b.className).indexOf('btn') !== -1 || String(b.className).indexOf('button') !== -1)); }) || payBtns[0];
                if (targetBtn) {
                  try { targetBtn.click(); } catch(e) {}
                  try { targetBtn.dispatchEvent(new MouseEvent('click', {bubbles:true, cancelable:true})); } catch(e) {}
                  try { if (targetBtn.parentElement) targetBtn.parentElement.click(); } catch(e) {}
                }
                return 'STEP_ORDER_CONFIRM:' + (targetBtn ? (targetBtn.tagName + ':' + targetBtn.innerText.trim()) : 'NO_BTN') + ' | ' + txt.replace(/\s+/g, ' ').slice(0, 75);
              }

              // 4) 已进入电量和充值页面（包含“剩余电量”或金额输入框）
              var pm = txt.match(/剩余电量[^\d]*([\d.]+\s*度)/);
              var bm = txt.match(/当前余额[^\d]*([\d.]+\s*元)/);
              if (pm || /确认金额|请输入充值金额|常用金额/.test(txt)) {
                var autoPay = ${if (elecAutoPay) "true" else "false"};
                var powerStr = pm ? pm[1] : '';
                var balStr = bm ? bm[1] : '';
                if (!autoPay && powerStr) {
                  return JSON.stringify({state: 'DONE_POWER', power: powerStr, balance: balStr});
                }
                if (autoPay) {
                  var nowP = Date.now();
                  if (window.__hygxyLastPayClickTs && nowP - window.__hygxyLastPayClickTs < 4000) {
                    return JSON.stringify({state: 'STEP_WAIT_MODAL', power: powerStr, balance: balStr});
                  }
                  window.__hygxyLastPayClickTs = nowP;
                  var amtEl = document.querySelector('input[type="number"], input[placeholder*="金额"], input[placeholder*="充值"]');
                  if (amtEl && amtEl.value !== ${JSONObject.quote(elecAutoAmount)}) setVal(amtEl, ${JSONObject.quote(elecAutoAmount)});
                  var clickedPay = clickByText(['立即支付', '立即充值', '确认充值', '下一步', '去充值', '充值'], false);
                  return JSON.stringify({state: 'STEP_FILL_PAY', power: powerStr, balance: balStr, clicked: clickedPay});
                }
                return JSON.stringify({state: 'DONE_POWER', power: powerStr, balance: balStr});
              }

              // 4) 掌上校园首页（明确含「充值缴费」且尚未进入校园充值列表页）
              if (txt.indexOf('充值缴费') !== -1 && txt.indexOf('北京路校区电费') === -1 && txt.indexOf('枚乘路校区电费') === -1) {
                var mc = clickByText(['充值缴费'], false);
                return 'STEP_HOME_MENU:' + mc;
              }

              // 5) 输入楼号+宿舍号页（必须排在楼栋匹配之前，因为该页标题也含「枚乘路校区电费」）
              var roomInput = document.querySelector('input[placeholder*="户号"], input[placeholder*="房间"], input[placeholder*="宿舍"], input[placeholder*="账号"], input[placeholder*="充值编号"], input[type="text"], input[type="tel"]');
              if (roomInput && isVisible(roomInput) && /下一步|查询|确定/.test(txt)) {
                setVal(roomInput, ${JSONObject.quote(elecAutoFullRoom)});
                var nextC = clickByText(['下一步', '查询', '确定'], false);
                return 'STEP_ROOM_INPUT:' + nextC;
              }

              // 6) 校园充值 6 大楼栋列表页（仅当同时包含多个校区且无输入框时触发，避开「预览」图片遮罩）
              if (txt.indexOf('北京路校区电费') !== -1 && txt.indexOf('枚乘路校区电费') !== -1) {
                var kws = $kwJson;
                var bClicked = null;
                var cands = Array.from(document.querySelectorAll('a, div, span, p, li')).filter(function(e){
                  var t = (e.innerText || '').trim();
                  return t.indexOf('预览') === -1 && t.length <= 36 && isVisible(e) && kws.some(function(k){ return t.indexOf(k) !== -1; });
                });
                if (cands.length > 0) {
                  var tgt = cands[0];
                  try { tgt.click(); } catch(e) {}
                  try { if (tgt.parentElement) tgt.parentElement.click(); } catch(e) {}
                  bClicked = (tgt.innerText || '').trim();
                }
                return 'STEP_BUILDING:' + (bClicked || 'NO_MATCH');
              }

              // 7) 商户/学校选择页（若点进电费项后出现「淮安大学」且无输入框）
              if (txt.indexOf('淮安大学') !== -1) {
                var sc = clickByText(['淮安大学'], false);
                if (sc) return 'STEP_SCHOOL:' + sc;
              }

              return 'WAITING:' + url.slice(0, 60) + '|' + txt.replace(/\s+/g, ' ').slice(0, 60);
            })();
        """.trimIndent()

        binding.webCampus.evaluateJavascript(js) { raw ->
            val res = raw?.trim()?.trim('"')?.replace("\\\"", "\"") ?: ""
            if (res.startsWith("LOGIN_ERR:")) {
                notifyCampusPasswordError(res.removePrefix("LOGIN_ERR:").trim())
                return@evaluateJavascript
            }
            if (res == "NEED_CREDS") {
                elecAutoActive = false
                dismissElecPayLoadingDialog()
                releaseHeadlessWeb(isCampus = true)
                refreshSessionStatusUi()
                Toast.makeText(this, "请填写电费充值账号密码", Toast.LENGTH_SHORT).show()
                showElecAccountSetupDialog(afterSaveStartAuto = true)
                return@evaluateJavascript
            }
            if (res.startsWith("PAY_URL:")) {
                val pUrl = res.removePrefix("PAY_URL:").trim()
                elecAutoActive = false
                dismissElecPayLoadingDialog()
                releaseHeadlessWeb(isCampus = true)
                refreshSessionStatusUi()
                openCashierDialog(pUrl, null)
                return@evaluateJavascript
            }
            if (res.startsWith("{")) {
                try {
                    val o = JSONObject(res)
                    val st = o.optString("state")
                    val p = o.optString("power")
                    val b = o.optString("balance")
                    if (p.isNotEmpty()) {
                        prefs.edit()
                            .putString("saved_power", p)
                            .putString("saved_balance", b)
                            .putString("saved_accountNo", binding.etAccountNo.text?.toString()?.trim().orEmpty())
                            .apply()
                        markSyncedToday("elec")
                        refreshSessionStatusUi()
                        binding.tvElecMatchedTip.text = "同步成功：剩余电量 $p" + if (b.isNotEmpty()) " · 当前余额 $b" else ""
                    }
                    if (st == "DONE_POWER") {
                        elecAutoActive = false
                        releaseHeadlessWebViews()
                        Toast.makeText(this, if (p.isNotEmpty()) "电量已刷新：$p" else "已进入电量页", Toast.LENGTH_SHORT).show()
                        return@evaluateJavascript
                    }
                } catch (_: Exception) {
                }
            }
            appendDebugTrace("HygxyElec", "step=" + res)
            binding.tvElecMatchedTip.text = "后台自动执行中：$res"
            if (elecAutoActive) {
                binding.webCampus.removeCallbacks(elecAutoRunnable)
                binding.webCampus.postDelayed(elecAutoRunnable, 900)
            }
        }
    }

    // ==================== 账号自动记忆与切换 ====================

    private fun autoFillLoginForm(isCampus: Boolean, url: String) {
        val acc = AccountManager.getActiveAccount(this)
        val u = if (isCampus) acc?.campusUser.orEmpty() else acc?.portalUser.orEmpty()
        val p = if (isCampus) acc?.campusPass.orEmpty() else acc?.portalPass.orEmpty()
        val js = if (isCampus) {
            """
            (function(){
              var uEl = document.getElementById('userName');
              var pEl = document.getElementById('pwd');
              if (!uEl || !pEl) return;
              if (!window.__hygxyCampListen) {
                window.__hygxyCampListen = true;
                var saveFn = function(){
                  if (uEl.value && pEl.value) HygxyCampusBridge.onLoginCredentials(uEl.value, pEl.value);
                };
                document.addEventListener('click', function(e){
                  if (e.target && (e.target.innerText||'').replace(/\s/g,'') === '登录') saveFn();
                }, true);
              }
              var uVal = ${JSONObject.quote(u)}, pVal = ${JSONObject.quote(p)};
              if (uVal && pVal && !uEl.value) {
                var setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
                setter.call(uEl, uVal); uEl.dispatchEvent(new Event('input', {bubbles:true}));
                setter.call(pEl, pVal); pEl.dispatchEvent(new Event('input', {bubbles:true}));
              }
            })();
            """.trimIndent()
        } else {
            val allowAutoSubmit = (url.contains("cas-new.hau.edu.cn") || url.contains("/cas/login") || url.contains("sso/login")) &&
                (System.currentTimeMillis() - lastCasAutoSubmitMs > 8000L) &&
                u.isNotBlank() && p.isNotBlank()
            if (allowAutoSubmit) lastCasAutoSubmitMs = System.currentTimeMillis()
            """
            (function(){
              var uEl = document.querySelector('#username, input[name="username"], input[placeholder*="学工号"], input[placeholder*="账号"]');
              var pEl = document.querySelector('#password, input[name="password"], input[type="password"]');
              if (!uEl || !pEl) return;
              if (!window.__hygxyCasListen) {
                window.__hygxyCasListen = true;
                var form = uEl.closest('form');
                if (form) form.addEventListener('submit', function(){
                  if (uEl.value && pEl.value) HygxyEduBridge.onPortalCredentials(uEl.value, pEl.value);
                }, true);
                document.addEventListener('click', function(e){
                  var t = (e.target && e.target.innerText) || '';
                  if (t.indexOf('登录') !== -1 || (e.target && e.target.type === 'submit')) {
                    if (uEl.value && pEl.value) HygxyEduBridge.onPortalCredentials(uEl.value, pEl.value);
                  }
                }, true);
              }
              var uVal = ${JSONObject.quote(u)}, pVal = ${JSONObject.quote(p)};
              if (uVal && pVal) {
                var errTxt = '';
                try {
                  var eEl = document.querySelector('#msg, .errors, .alert-danger, .alert, [class*="error"], [class*="err"]');
                  if (eEl) errTxt = (eEl.innerText || '').trim();
                } catch(e) {}
                var bodyStr = (document.body && document.body.innerText) || '';
                var errM = (errTxt + ' ' + bodyStr).match(/(用户名或密码[^。\n]{0,16}|账号或密码[^。\n]{0,16}|密码错误|密码有误|密码不正确|认证失败|登录失败[^。\n]{0,16}|验证码错误|账号已锁定|无效凭证)/);
                if (${if (portalLoginSubmitted) "true" else "false"} && errM) {
                  HygxyEduBridge.onPortalLoginError(errM[1]);
                  return;
                }
                var setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
                if (${if (portalLoginVerifying) "true" else "false"} || !uEl.value) {
                  setter.call(uEl, uVal); uEl.dispatchEvent(new Event('input', {bubbles:true}));
                }
                if (${if (portalLoginVerifying) "true" else "false"} || !pEl.value) {
                  setter.call(pEl, pVal); pEl.dispatchEvent(new Event('input', {bubbles:true}));
                }
                var hasErr = !!errM;
                if (${if (allowAutoSubmit) "true" else "false"} && !hasErr) {
                  setTimeout(function(){
                    var btns = Array.from(document.querySelectorAll('button, input[type="submit"], div'));
                    var lb = btns.find(function(b){
                      var t = (b.innerText || b.value || '').trim();
                      return (t === '登录' || t === '登 录') && b.offsetParent !== null;
                    });
                    if (lb) {
                      HygxyEduBridge.onPortalLoginSubmitted();
                      lb.click();
                    }
                  }, 450);
                }
              }
            })();
            """.trimIndent()
        }
        if (isCampus) binding.webCampus.evaluateJavascript(js, null)
        else binding.webPortal.evaluateJavascript(js, null)
    }

    private fun setupAccountSettings() {
        renderSavedAccounts()
        binding.btnAddSwitchAccount.setOnClickListener { showAddAccountDialog() }
    }

    private fun renderSavedAccounts() {
        val density = resources.displayMetrics.density
        val list = AccountManager.getAccounts(this)
        val active = AccountManager.getActiveAccount(this)
        binding.listSavedAccounts.removeAllViews()
        if (list.isEmpty()) {
            binding.listSavedAccounts.addView(TextView(this).apply {
                text = "暂无已记住的账号，登录后会自动记住或点下方「登录其他人账号」"
                textSize = 12f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_sub))
            })
            return
        }
        list.forEach { acc ->
            val isCur = active?.id == acc.id
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_pill)
                val p = (12 * density).toInt()
                setPadding(p, (8 * density).toInt(), p, (8 * density).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (6 * density).toInt() }
            }
            val tv = TextView(this).apply {
                text = (if (isCur) "✓ [当前] " else "") + acc.displayTitle() +
                    "\n官网: ${acc.portalUser.ifEmpty { "未填" }}  电费: ${acc.campusUser.ifEmpty { "未填" }}"
                textSize = 12f
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_main))
                setOnClickListener { switchToAccount(acc) }
            }
            val btnDel = TextView(this).apply {
                text = "删除"
                textSize = 11f
                setPadding((8 * density).toInt(), (4 * density).toInt(), (4 * density).toInt(), (4 * density).toInt())
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_sub))
                setOnClickListener {
                    AccountManager.deleteAccount(this@MainActivity, acc.id)
                    renderSavedAccounts()
                }
            }
            row.addView(tv)
            row.addView(btnDel)
            binding.listSavedAccounts.addView(row)
        }
    }

    private fun showAddAccountDialog() {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val etLabel = styledEditText("账号备注（如：室友/本人）")
        val etPortalU = styledEditText("官网学号（用于课表/一卡通/晨跑）")
        val etPortalP = styledEditText("官网密码", isPassword = true)
        val etCampusU = styledEditText("电费充值账号（手机号）")
        val etCampusP = styledEditText("电费充值密码", isPassword = true)
        wrap.addView(etLabel); wrap.addView(etPortalU); wrap.addView(etPortalP); wrap.addView(etCampusU); wrap.addView(etCampusP)

        buildRoundedDialog("添加并切换他人账号（记住密码）", wrap, "保存并切换登录") {
            val acc = AccountManager.SavedAccount(
                id = "acc_${System.currentTimeMillis()}",
                label = etLabel.text.toString().trim(),
                portalUser = etPortalU.text.toString().trim(),
                portalPass = etPortalP.text.toString(),
                campusUser = etCampusU.text.toString().trim(),
                campusPass = etCampusP.text.toString()
            )
            AccountManager.saveOrUpdateAccount(this, acc)
            renderSavedAccounts()
            switchToAccount(acc)
        }
    }

    private fun switchToAccount(acc: AccountManager.SavedAccount) {
        AccountManager.setActiveAccount(this, acc.id)
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        binding.webCampus.evaluateJavascript("localStorage.clear();", null)
        binding.webPortal.evaluateJavascript("localStorage.clear();", null)
        prefs.edit()
            .remove("sessionToken")
            .remove("userInfoId")
            .remove("userName")
            .remove("portal_logged")
            .remove("superapp_idToken")
            .remove("saved_power")
            .remove("saved_balance")
            .remove("ecard_balance")
            .remove("ecard_records_text")
            .remove("edu_exams_text")
            .remove("sync_date_edu")
            .remove("sync_week_schedule")
            .remove("morning_run_manual_logged")
            .remove("edu_manual_logged")
            .apply()
        ScheduleManager.clearCourses(this)
        renderSavedAccounts()
        renderScheduleGrid()
        renderTodayTab()
        refreshSessionStatusUi()
        refreshEcardUiFromPrefs()
        Toast.makeText(this, "已切换为「${acc.displayTitle()}」", Toast.LENGTH_SHORT).show()
        val hasPortal = acc.portalUser.isNotBlank() && acc.portalPass.isNotBlank()
        val hasCampus = acc.campusUser.isNotBlank() && acc.campusPass.isNotBlank()
        if (!hasPortal && !hasCampus) {
            startLoginWizard()
        } else {
            if (hasCampus) verifyCampusLoginHeadless(startElecAfter = binding.etAccountNo.text?.isNotBlank() == true, forceResetSession = true)
            if (hasPortal) verifyPortalLoginHeadless(forceResetSession = true)
        }
    }

    // ==================== 上课前系统通知 ====================

    private fun setupReminderSettings() {
        val enabled = CourseAlarmHelper.isEnabled(this)
        binding.switchRemind.isChecked = enabled
        binding.tvRemindStatus.text = if (enabled) {
            CourseAlarmHelper.scheduleNextReminder(this)
        } else {
            "未开启（当前提前 ${CourseAlarmHelper.getLeadMinutes(this)} 分钟）"
        }

        binding.switchRemind.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED
                ) {
                    notifyPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            CourseAlarmHelper.setConfig(this, isChecked, CourseAlarmHelper.getLeadMinutes(this))
            binding.tvRemindStatus.text = CourseAlarmHelper.scheduleNextReminder(this)
        }

        fun updateLead(min: Int) {
            CourseAlarmHelper.setConfig(this, binding.switchRemind.isChecked, min)
            binding.tvRemindStatus.text = if (binding.switchRemind.isChecked) {
                CourseAlarmHelper.scheduleNextReminder(this)
            } else {
                "已设定提前 $min 分钟（开启开关生效）"
            }
            Toast.makeText(this, "已设置提前 $min 分钟提醒", Toast.LENGTH_SHORT).show()
        }

        binding.chipLead10.setOnClickListener { updateLead(10) }
        binding.chipLead15.setOnClickListener { updateLead(15) }
        binding.chipLead30.setOnClickListener { updateLead(30) }
        binding.chipLeadCustom.setOnClickListener {
            val et = styledEditText(
                "输入提前分钟数 (如 25)",
                CourseAlarmHelper.getLeadMinutes(this@MainActivity).toString(),
                isNumber = true
            )
            buildRoundedDialog("自定义提前通知时间（分钟）", et, "确定") {
                val m = et.text.toString().toIntOrNull()
                if (m != null && m in 1..120) updateLead(m)
            }
        }

        binding.btnSetRealWeek.setOnClickListener {
            val et = styledEditText(
                "输入当前校历周次 (1-25)",
                ScheduleManager.getCurrentRealWeek(this@MainActivity).toString(),
                isNumber = true
            )
            buildRoundedDialog("设置当前校历第几周", et, "保存") {
                val w = et.text.toString().toIntOrNull() ?: return@buildRoundedDialog
                ScheduleManager.setCurrentRealWeek(this, w)
                currentWeek = w.coerceIn(1, 25)
                binding.tvWeekTitle.text = "第 $currentWeek 周"
                setupGreetingHeader()
                renderScheduleGrid()
                renderTodayTab()
                if (binding.switchRemind.isChecked) {
                    binding.tvRemindStatus.text = CourseAlarmHelper.scheduleNextReminder(this)
                }
            }
        }

        binding.btnTestNotify.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notifyPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return@setOnClickListener
            }
            CourseReminderReceiver.showNotification(
                this,
                "上课提醒测试：大学英语 I",
                "时间：08:00 - 09:40  地点：21401（提前 ${CourseAlarmHelper.getLeadMinutes(this)} 分钟）"
            )
            Toast.makeText(this, "已发送测试通知到状态栏", Toast.LENGTH_SHORT).show()
        }
    }

    private fun setupAboutSettings() {
        val verText = try {
            @Suppress("DEPRECATION")
            val pi = packageManager.getPackageInfo(packageName, 0)
            val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pi.longVersionCode else pi.versionCode.toLong()
            "当前版本：v${pi.versionName ?: "3.0.1"} (Build $code)"
        } catch (_: Exception) {
            "当前版本：v3.0.1"
        }
        binding.tvAboutVersion.text = verText
        binding.tvAboutGithub.text = "GitHub 开源地址：$GITHUB_REPO_URL"
        binding.btnAboutOpenGithub.setOnClickListener {
            try {
                startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(GITHUB_REPO_URL)).apply {
                    addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                })
            } catch (_: Exception) {
                Toast.makeText(this, "未找到可用浏览器，请先复制地址打开", Toast.LENGTH_SHORT).show()
            }
        }
        binding.btnAboutCopyGithub.setOnClickListener {
            val cb = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cb.setPrimaryClip(android.content.ClipData.newPlainText("GitHub", GITHUB_REPO_URL))
            Toast.makeText(this, "已复制 GitHub 仓库地址", Toast.LENGTH_SHORT).show()
        }
        binding.btnAboutViewSecurity.setOnClickListener {
            showPrivacyDisclaimerDialog(readOnly = true)
        }
    }

    // ==================== 主题设置 ====================

    private fun setupThemeSettings() {
        val density = resources.displayMetrics.density
        binding.gridThemes.removeAllViews()
        AppThemePalette.entries.forEach { palette ->
            val chip = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_pill)
                val padH = (14 * density).toInt()
                val padV = (10 * density).toInt()
                setPadding(padH, padV, padH, padV)
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins((4 * density).toInt(), (4 * density).toInt(), (4 * density).toInt(), (4 * density).toInt())
                }
                setOnClickListener {
                    prefs.edit().putString("themeId", palette.id).apply()
                    applyThemePalette(palette)
                    Toast.makeText(this@MainActivity, "已切换：${palette.label}", Toast.LENGTH_SHORT).show()
                }
            }
            val dot = View(this).apply {
                val size = (16 * density).toInt()
                layoutParams = LinearLayout.LayoutParams(size, size).apply { marginEnd = (10 * density).toInt() }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(palette.primaryColor)
                }
            }
            val tv = TextView(this).apply {
                text = palette.label
                textSize = 13f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_main))
            }
            chip.addView(dot)
            chip.addView(tv)
            binding.gridThemes.addView(chip)
        }

        binding.btnModeSystem.setOnClickListener { setNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM) }
        binding.btnModeLight.setOnClickListener { setNightMode(AppCompatDelegate.MODE_NIGHT_NO) }
        binding.btnModeDark.setOnClickListener { setNightMode(AppCompatDelegate.MODE_NIGHT_YES) }
    }

    private fun setNightMode(mode: Int) {
        prefs.edit().putInt("nightMode", mode).apply()
        AppCompatDelegate.setDefaultNightMode(mode)
    }

    private fun applyThemePalette(palette: AppThemePalette) {
        val density = resources.displayMetrics.density
        binding.cardTodayHero.background = palette.createHeroDrawable(20f, density)
        binding.cardHero.background = palette.createHeroDrawable(20f, density)
        binding.btnSubmitOrder.backgroundTintList = ColorStateList.valueOf(palette.primaryColor)
        binding.btnRestartWizard.strokeColor = ColorStateList.valueOf(palette.primaryColor)
        binding.btnRestartWizard.setTextColor(palette.primaryColor)
        binding.btnSetRealWeek.setTextColor(palette.primaryColor)
        binding.btnTestNotify.setTextColor(palette.primaryColor)
        binding.btnAddSwitchAccount.backgroundTintList = ColorStateList.valueOf(palette.primaryColor)
        binding.btnWizardNext.backgroundTintList = ColorStateList.valueOf(palette.primaryColor)
        binding.btnQueryElecDetail.setTextColor(palette.primaryColor)
        binding.btnElecSetup.setTextColor(palette.primaryColor)
        binding.btnEcardRecords.setTextColor(palette.primaryColor)
        binding.btnCustomizeBubbles.setTextColor(palette.primaryColor)
        binding.btnAboutOpenGithub.setTextColor(palette.primaryColor)
        binding.btnAboutCopyGithub.setTextColor(palette.primaryColor)
        binding.btnAboutViewSecurity.setTextColor(palette.primaryColor)
        binding.progressBar.progressTintList = ColorStateList.valueOf(palette.primaryColor)
        updateCampusChipsUi()
        binding.bottomNav.setAccentColor(palette.primaryColor)
        applyBubbleCustomColors(palette)
    }

    private fun applyBubbleCustomColors(palette: AppThemePalette = AppThemePalette.fromId(prefs.getString("themeId", AppThemePalette.SKY_BLUE.id))) {
        val density = resources.displayMetrics.density
        val isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

        fun makeBubbleGrad(c: Int): GradientDrawable {
            val hsv = FloatArray(3)
            Color.colorToHSV(c, hsv)
            hsv[0] = (hsv[0] + 18f) % 360f
            hsv[2] = (hsv[2] * 0.85f).coerceIn(0.18f, 1f)
            val endColor = Color.HSVToColor(hsv)
            return GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(c, endColor)).apply {
                cornerRadius = 20f * density
            }
        }

        val c1 = prefs.getString("bubble_color_1", "").orEmpty()
        binding.cardHero.background = if (c1.isNotEmpty()) {
            try { makeBubbleGrad(Color.parseColor(c1)) } catch (_: Exception) { palette.createHeroDrawable(20f, density) }
        } else {
            palette.createHeroDrawable(20f, density)
        }

        val c2 = prefs.getString("bubble_color_2", "").orEmpty()
        binding.cardEcardEntry.background = if (c2.isNotEmpty()) {
            try { makeBubbleGrad(Color.parseColor(c2)) } catch (_: Exception) { ContextCompat.getDrawable(this, R.drawable.bg_ecard_gradient) }
        } else {
            ContextCompat.getDrawable(this, R.drawable.bg_ecard_gradient)
        }

        val c3 = prefs.getString("bubble_color_3", "").orEmpty()
        if (c3.isNotEmpty()) {
            try {
                val parsed = Color.parseColor(c3)
                binding.cardCampusPortalHub.setCardBackgroundColor(ColorUtils.setAlphaComponent(parsed, if (isDark) 58 else 32))
                binding.cardCampusPortalHub.strokeColor = ColorUtils.setAlphaComponent(parsed, if (isDark) 150 else 110)
            } catch (_: Exception) {
                binding.cardCampusPortalHub.setCardBackgroundColor(ContextCompat.getColor(this, R.color.card_bg))
                binding.cardCampusPortalHub.strokeColor = ContextCompat.getColor(this, R.color.card_stroke)
            }
        } else {
            binding.cardCampusPortalHub.setCardBackgroundColor(ContextCompat.getColor(this, R.color.card_bg))
            binding.cardCampusPortalHub.strokeColor = ContextCompat.getColor(this, R.color.card_stroke)
        }

        val c4 = prefs.getString("bubble_color_4", "").orEmpty()
        binding.cardPickupEntry.background = if (c4.isNotEmpty()) {
            try { makeBubbleGrad(Color.parseColor(c4)) } catch (_: Exception) { ContextCompat.getDrawable(this, R.drawable.bg_pickup_gradient) }
        } else {
            ContextCompat.getDrawable(this, R.drawable.bg_pickup_gradient)
        }
    }

    private fun showBubbleColorDialog(initialTab: Int) {
        val density = resources.displayMetrics.density
        var activeIdx = initialTab.coerceIn(0, 3)
        val keys = arrayOf("bubble_color_1", "bubble_color_2", "bubble_color_3", "bubble_color_4")
        val names = arrayOf("电费", "校园卡", "教务·晨跑", "快递取件")
        val defaults = arrayOf("#2563EB", "#10B981", "#64748B", "#F97316")
        val workingColors = IntArray(4) { i ->
            val saved = prefs.getString(keys[i], "").orEmpty().ifEmpty { defaults[i] }
            try { Color.parseColor(saved) } catch (_: Exception) { Color.parseColor(defaults[i]) }
        }
        val customized = BooleanArray(4) { i -> prefs.getString(keys[i], "").orEmpty().isNotEmpty() }

        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val tabRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, (10 * density).toInt())
        }
        val tabBtns = ArrayList<TextView>()
        val previewBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((14 * density).toInt(), (12 * density).toInt(), (14 * density).toInt(), (12 * density).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * density).toInt() }
        }
        val tvPreview = TextView(this).apply {
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        }
        previewBox.addView(tvPreview)

        val sbR = android.widget.SeekBar(this).apply { max = 255 }
        val sbG = android.widget.SeekBar(this).apply { max = 255 }
        val sbB = android.widget.SeekBar(this).apply { max = 255 }

        fun refreshPreview() {
            val c = workingColors[activeIdx]
            val hex = String.format("#%06X", 0xFFFFFF and c)
            tvPreview.text = "${names[activeIdx]} · 当前颜色 $hex"
            val hsv = FloatArray(3)
            Color.colorToHSV(c, hsv)
            tvPreview.setTextColor(if (hsv[2] > 0.85f && hsv[1] < 0.25f) Color.parseColor("#0F172A") else Color.WHITE)
            previewBox.background = GradientDrawable().apply {
                setColor(c)
                cornerRadius = 14f * density
            }
            tabBtns.forEachIndexed { idx, tv ->
                if (idx == activeIdx) {
                    tv.setTextColor(Color.WHITE)
                    tv.background = GradientDrawable().apply {
                        setColor(Color.parseColor("#2563EB"))
                        cornerRadius = 12f * density
                    }
                } else {
                    tv.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_main))
                    tv.background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_pill)
                }
            }
        }

        fun syncSeekBarsFromActive() {
            val c = workingColors[activeIdx]
            sbR.progress = Color.red(c)
            sbG.progress = Color.green(c)
            sbB.progress = Color.blue(c)
            refreshPreview()
        }

        names.forEachIndexed { i, title ->
            val tb = TextView(this).apply {
                text = title
                textSize = 11.5f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setPadding(0, (8 * density).toInt(), 0, (8 * density).toInt())
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (i < names.lastIndex) marginEnd = (6 * density).toInt()
                }
                setOnClickListener {
                    activeIdx = i
                    syncSeekBarsFromActive()
                }
            }
            tabBtns.add(tb)
            tabRow.addView(tb)
        }

        val presetGrid = GridLayout(this).apply {
            columnCount = 4
            setPadding(0, (2 * density).toInt(), 0, (10 * density).toInt())
        }
        val presets = listOf(
            "极光蓝" to "#2563EB", "薄荷青" to "#10B981", "薰衣紫" to "#7C3AED", "樱花粉" to "#EC4899",
            "日落橙" to "#F97316", "琥珀金" to "#EAB308", "高级灰" to "#475569", "酷炫黑" to "#1E293B"
        )
        presets.forEach { (label, hex) ->
            val cVal = Color.parseColor(hex)
            val chip = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                setPadding((6 * density).toInt(), (7 * density).toInt(), (6 * density).toInt(), (7 * density).toInt())
                background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_pill)
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins((3 * density).toInt(), (3 * density).toInt(), (3 * density).toInt(), (3 * density).toInt())
                }
                setOnClickListener {
                    workingColors[activeIdx] = cVal
                    customized[activeIdx] = true
                    syncSeekBarsFromActive()
                }
            }
            val dot = View(this).apply {
                val sz = (12 * density).toInt()
                layoutParams = LinearLayout.LayoutParams(sz, sz).apply { marginEnd = (4 * density).toInt() }
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(cVal) }
            }
            val tv = TextView(this).apply {
                text = label
                textSize = 10.5f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_main))
            }
            chip.addView(dot); chip.addView(tv)
            presetGrid.addView(chip)
        }

        val listener = object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) {
                    workingColors[activeIdx] = Color.rgb(sbR.progress, sbG.progress, sbB.progress)
                    customized[activeIdx] = true
                    refreshPreview()
                }
            }
            override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
        }
        sbR.setOnSeekBarChangeListener(listener)
        sbG.setOnSeekBarChangeListener(listener)
        sbB.setOnSeekBarChangeListener(listener)

        fun labeledSlider(lbl: String, sb: android.widget.SeekBar): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (3 * density).toInt(), 0, (3 * density).toInt())
            addView(TextView(this@MainActivity).apply {
                text = lbl
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_sub))
                layoutParams = LinearLayout.LayoutParams((28 * density).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT)
            })
            addView(sb, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }

        val btnReset = TextView(this).apply {
            text = "恢复四个气泡默认配色"
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_sub))
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_pill)
            setPadding(0, (9 * density).toInt(), 0, (9 * density).toInt())
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = (8 * density).toInt()
            }
            setOnClickListener {
                prefs.edit().remove("bubble_color_1").remove("bubble_color_2").remove("bubble_color_3").remove("bubble_color_4").apply()
                for (i in 0..3) {
                    workingColors[i] = Color.parseColor(defaults[i])
                    customized[i] = false
                }
                syncSeekBarsFromActive()
                applyBubbleCustomColors()
                Toast.makeText(this@MainActivity, "已恢复默认气泡配色", Toast.LENGTH_SHORT).show()
            }
        }

        wrap.addView(tabRow)
        wrap.addView(previewBox)
        wrap.addView(presetGrid)
        wrap.addView(labeledSlider("红", sbR))
        wrap.addView(labeledSlider("绿", sbG))
        wrap.addView(labeledSlider("蓝", sbB))
        wrap.addView(btnReset)
        syncSeekBarsFromActive()

        buildRoundedDialog("自定义校园服务气泡颜色", wrap, "保存并应用", "取消") {
            val ed = prefs.edit()
            for (i in 0..3) {
                if (customized[i]) {
                    ed.putString(keys[i], String.format("#%06X", 0xFFFFFF and workingColors[i]))
                }
            }
            ed.apply()
            applyBubbleCustomColors()
            Toast.makeText(this, "气泡颜色已更新", Toast.LENGTH_SHORT).show()
        }
    }

    private fun appendDebugTrace(tag: String, msg: String) {
        android.util.Log.w(tag, msg)
        val prev = prefs.getString("debug_trace", "").orEmpty()
        val lines = (prev.lines().filter { it.isNotBlank() } + "$tag: ${msg.take(200)}").takeLast(30)
        prefs.edit().putString("debug_trace", lines.joinToString("\n")).apply()
    }

    private fun openInDefaultBrowser(url: String) {
        try {
            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)).apply {
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
            binding.tvElecMatchedTip.text = "已跳转系统默认浏览器打开官方支付，请在浏览器完成微信付款"
            Toast.makeText(this, "已跳转默认浏览器打开官方支付", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "无法打开默认浏览器：${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun showElecPayLoadingDialog() {
        dismissElecPayLoadingDialog()
        if (isFinishing || isDestroyed) return
        val density = resources.displayMetrics.density
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding((22 * density).toInt(), (24 * density).toInt(), (22 * density).toInt(), (20 * density).toInt())
            background = GradientDrawable().apply {
                setColor(ContextCompat.getColor(this@MainActivity, R.color.card_bg))
                setStroke((1 * density).toInt(), ContextCompat.getColor(this@MainActivity, R.color.card_stroke))
                cornerRadius = 22f * density
            }
        }
        card.addView(android.widget.ProgressBar(this).apply {
            isIndeterminate = true
            layoutParams = LinearLayout.LayoutParams((42 * density).toInt(), (42 * density).toInt()).apply {
                bottomMargin = (14 * density).toInt()
            }
        })
        card.addView(TextView(this).apply {
            text = "正在加载微信收银台..."
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_main))
            gravity = Gravity.CENTER
        })
        card.addView(TextView(this).apply {
            text = "第一次使用连接充值通道等待时间可能较长，请耐心等候"
            textSize = 12.5f
            setLineSpacing(4f, 1.15f)
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_sub))
            gravity = Gravity.CENTER
            setPadding(0, (6 * density).toInt(), 0, 0)
        })
        val dlg = AlertDialog.Builder(this).setView(card).create()
        dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dlg.setCanceledOnTouchOutside(false)
        dlg.setOnCancelListener {
            binding.webCampus.removeCallbacks(elecPayTimeoutRunnable)
            elecAutoActive = false
            elecPayLoadingDialog = null
        }
        elecPayLoadingDialog = dlg
        dlg.show()
        binding.webCampus.removeCallbacks(elecPayTimeoutRunnable)
        binding.webCampus.postDelayed(elecPayTimeoutRunnable, 6000L)
    }

    private fun dismissElecPayLoadingDialog() {
        binding.webCampus.removeCallbacks(elecPayTimeoutRunnable)
        try {
            elecPayLoadingDialog?.dismiss()
        } catch (_: Exception) {
        }
        elecPayLoadingDialog = null
    }

    private fun onElecPayLoadTimeout() {
        if (!elecAutoActive || !elecAutoPay) return
        elecAutoActive = false
        binding.webCampus.removeCallbacks(elecAutoRunnable)
        dismissElecPayLoadingDialog()
        releaseHeadlessWeb(isCampus = true)
        if (isFinishing || isDestroyed) return
        val savedPower = prefs.getString("saved_power", "").orEmpty().ifEmpty { "-- 度" }
        binding.tvHeroElecPower.text = savedPower
        binding.tvElecMatchedTip.text = "加载超时，请刷新电量再点充值"
        showRoundedMessageDialog(
            title = "加载超时",
            message = "充值页面加载已超过 6 秒，请先点击「刷新电量」后再点充值。",
            posText = "刷新电量",
            negText = "知道了"
        ) {
            startElecAutomation(autoPay = false)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun openCashierDialog(payUrl: String?, payHtml: String?) {
        dismissElecPayLoadingDialog()
        val density = resources.displayMetrics.density
        var dlgRef: AlertDialog? = null
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }

        val qrBmp = if (!payUrl.isNullOrBlank()) QrBitmapHelper.generateBitmap(payUrl, 680) else null
        if (qrBmp != null && payUrl != null) {
            val payNo = Uri.parse(payUrl).getQueryParameter("pay_no").orEmpty()
            val roomLabel = elecAutoFullRoom.ifEmpty { binding.etAccountNo.text?.toString().orEmpty() }
            val amtLabel = elecAutoAmount.ifEmpty { binding.etAmount.text?.toString().orEmpty().ifEmpty { "50" } }

            val amtTv = TextView(this).apply {
                text = "¥ $amtLabel"
                textSize = 28f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#0F172A"))
                gravity = Gravity.CENTER
            }
            val metaTv = TextView(this).apply {
                text = "淮安大学宿舍电费 · 房间 ${roomLabel.ifEmpty { "已选宿舍" }}" +
                    if (payNo.isNotEmpty()) "\n支付单号：$payNo" else ""
                textSize = 12f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_sub))
                gravity = Gravity.CENTER
                setPadding(0, (4 * density).toInt(), 0, (10 * density).toInt())
            }
            val qrCard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                val pad = (14 * density).toInt()
                setPadding(pad, pad, pad, pad)
                background = GradientDrawable().apply {
                    setColor(Color.WHITE)
                    cornerRadius = 18f * density
                    setStroke((1 * density).toInt(), ContextCompat.getColor(this@MainActivity, R.color.card_stroke))
                }
            }
            val ivQr = android.widget.ImageView(this).apply {
                val sz = (220 * density).toInt()
                layoutParams = LinearLayout.LayoutParams(sz, sz)
                setImageBitmap(qrBmp)
            }
            qrCard.addView(ivQr)

            val noteTv = TextView(this).apply {
                text = "学校商户仅授权微信内部付款（不支持浏览器外跳）。\n点击下方按钮保存收款码并打开微信「扫一扫 → 相册选图」即可 1 秒完成支付。"
                textSize = 11.5f
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_sub))
                setPadding(0, (10 * density).toInt(), 0, (10 * density).toInt())
            }
            val btnSaveAndScan = TextView(this).apply {
                text = "保存付款码并打开微信扫一扫"
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#07C160"))
                    cornerRadius = 14f * density
                }
                setPadding(0, (13 * density).toInt(), 0, (13 * density).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                setOnClickListener {
                    saveBitmapAndLaunchWechat(qrBmp, payUrl)
                }
            }
            val btnCopyLink = TextView(this).apply {
                text = "复制支付链接去微信打开"
                textSize = 12.5f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.primary))
                background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_pill)
                setPadding(0, (10 * density).toInt(), 0, (10 * density).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = (8 * density).toInt() }
                setOnClickListener {
                    val cb = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cb.setPrimaryClip(android.content.ClipData.newPlainText("payUrl", payUrl))
                    Toast.makeText(this@MainActivity, "链接已复制，请在微信内点开完成付款", Toast.LENGTH_SHORT).show()
                    val wx = packageManager.getLaunchIntentForPackage("com.tencent.mm")
                    if (wx != null) {
                        wx.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        startActivity(wx)
                    }
                }
            }
            wrap.addView(amtTv)
            wrap.addView(metaTv)
            wrap.addView(qrCard)
            wrap.addView(noteTv)
            wrap.addView(btnSaveAndScan)
            wrap.addView(btnCopyLink)

            dlgRef = buildRoundedDialog(
                title = "微信付款确认",
                body = wrap,
                posText = "我已支付 · 刷新电量",
                negText = "关闭",
                onCancel = { qrBmp.recycle() },
                wrapScroll = false,
                onPositive = {
                    qrBmp.recycle()
                    startElecAutomation(autoPay = false)
                }
            )
            return
        }

        val payWeb = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (390 * density).toInt()
            )
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.userAgentString = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val u = request?.url?.toString()
                    val handled = PayWebHelper.handleUrlOverride(this@MainActivity, view, u)
                    if (handled && u != null && (u.startsWith("weixin://", true) || u.startsWith("alipays://", true))) {
                        binding.tvElecMatchedTip.text = "已唤起微信支付，请在微信确认付款"
                        postDelayed({ dlgRef?.dismiss() }, 500)
                    }
                    return handled
                }
            }
        }
        wrap.addView(payWeb)
        if (payUrl != null) payWeb.loadUrl(payUrl)
        else if (payHtml != null) payWeb.loadDataWithBaseURL(SlApiClient.BASE_URL, payHtml, "text/html", "UTF-8", null)

        dlgRef = buildRoundedDialog(
            title = "微信支付收银台",
            body = wrap,
            posText = "我已支付 · 刷新电量",
            negText = "关闭",
            onCancel = { payWeb.destroy() },
            wrapScroll = false,
            onPositive = { startElecAutomation(autoPay = false) }
        )
    }

    private fun saveBitmapAndLaunchWechat(bmp: Bitmap, payUrl: String) {
        try {
            val cb = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cb.setPrimaryClip(android.content.ClipData.newPlainText("payUrl", payUrl))
            val name = "HygxyPay_${System.currentTimeMillis()}.png"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES)
                }
            }
            val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                contentResolver.openOutputStream(uri)?.use { out ->
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
            }
            Toast.makeText(this, "付款码已存至相册，正在打开微信扫一扫...", Toast.LENGTH_SHORT).show()
            try {
                startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse("weixin://scanqrcode")).apply {
                    addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                })
            } catch (_: Exception) {
                val wx = packageManager.getLaunchIntentForPackage("com.tencent.mm")
                if (wx != null) {
                    wx.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(wx)
                }
            }
        } catch (e: Exception) {
            Toast.makeText(this, "保存失败：${e.message}", Toast.LENGTH_SHORT).show()
        }
    }
}
