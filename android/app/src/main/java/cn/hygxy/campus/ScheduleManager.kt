package cn.hygxy.campus

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 课程表与待办事项本地持久化管理（支持按周次动态筛选 + 总课表解析 + 脏数据清洗）。
 */
object ScheduleManager {
    const val MAX_WEEK = 18
    private const val PREF = "hygxy_schedule"
    private const val KEY_COURSES = "courses_v2_json"
    private const val KEY_TODOS = "todos_json"
    private const val KEY_CUR_WEEK = "current_real_week"

    data class CourseItem(
        val name: String,
        val room: String,
        val teacher: String = "",
        val dayOfWeek: Int,   // 1=周一 .. 7=周日
        val startSlot: Int,   // 1..5
        val weeks: List<Int>, // 有效周次列表
        val weekLabel: String,
        val colorHex: String
    )

    data class TodoItem(
        val title: String,
        val timeHint: String,
        var done: Boolean = false
    )

    // 柔和彩色标识色（配合半透明卡片背景使用）
    private val PALETTE = listOf(
        "#3B82F6", "#10B981", "#F59E0B", "#8B5CF6", "#EC4899", "#06B6D4"
    )

    fun cleanCourseField(raw: String): String {
        if (raw.isBlank()) return ""
        return raw
            .replace(Regex("<[^>]*>"), " ")
            .replace("&nbsp;", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun isCorruptedCourseName(name: String): Boolean {
        val t = name.trim()
        return t.isEmpty() ||
            t.contains("<br", ignoreCase = true) ||
            t.contains("</p", ignoreCase = true) ||
            t.startsWith("课程学分") ||
            t.startsWith("课程属性") ||
            t.startsWith("课程性质")
    }

    fun getCurrentRealWeek(context: Context): Int =
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getInt(KEY_CUR_WEEK, 15).coerceIn(1, MAX_WEEK)

    fun setCurrentRealWeek(context: Context, week: Int) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putInt(KEY_CUR_WEEK, week.coerceIn(1, MAX_WEEK)).apply()
    }

    /**
     * 过滤超出 18 周的无效课程，并自动合并/去重旧版带「..」截断且无教师的重复课。
     */
    fun deduplicateCourses(rawList: List<CourseItem>): List<CourseItem> {
        val cleaned = rawList.mapNotNull { item ->
            if (isCorruptedCourseName(item.name)) return@mapNotNull null
            val cname = cleanCourseField(item.name)
            if (cname.isEmpty()) return@mapNotNull null
            val validWeeks = item.weeks.filter { it in 1..MAX_WEEK }.distinct().sorted()
            if (item.weeks.isNotEmpty() && validWeeks.isEmpty()) return@mapNotNull null
            item.copy(
                name = cname,
                room = cleanCourseField(item.room),
                teacher = cleanCourseField(item.teacher),
                weeks = validWeeks.ifEmpty { (1..MAX_WEEK).toList() }
            )
        }

        fun normalizeCore(s: String): String =
            s.replace("..", "").replace("…", "").replace("（", "(").replace("）", ")")
                .replace(Regex("[\\s(（].*"), "").lowercase()

        fun qualityScore(c: CourseItem): Int {
            var sc = 0
            if (c.teacher.isNotBlank()) sc += 10
            if (!c.name.contains("..") && !c.name.contains("…")) sc += 6
            if (!c.weekLabel.contains("1-20") && !c.weekLabel.contains("1-19")) sc += 4
            sc += c.name.length.coerceAtMost(20)
            return sc
        }

        val kept = mutableListOf<CourseItem>()
        for (item in cleaned) {
            val idx = kept.indexOfFirst { exist ->
                if (exist.dayOfWeek != item.dayOfWeek || exist.startSlot != item.startSlot) return@indexOfFirst false
                val sameRoom = exist.room.isNotBlank() && item.room.isNotBlank() && exist.room == item.room
                val n1 = normalizeCore(exist.name)
                val n2 = normalizeCore(item.name)
                val sameName = n1.isNotEmpty() && n2.isNotEmpty() && (n1 == n2 || n1.startsWith(n2) || n2.startsWith(n1))
                sameName && (sameRoom || exist.room.isBlank() || item.room.isBlank())
            }
            if (idx == -1) {
                kept.add(item)
            } else if (qualityScore(item) > qualityScore(kept[idx])) {
                kept[idx] = item
            }
        }
        return kept
    }

    fun getCourses(context: Context): List<CourseItem> {
        val sp = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val raw = sp.getString(KEY_COURSES, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            var dirtyFound = false
            val list = (0 until arr.length()).mapNotNull { idx ->
                val o = arr.getJSONObject(idx)
                val rawName = o.optString("name")
                if (isCorruptedCourseName(rawName)) {
                    dirtyFound = true
                    return@mapNotNull null
                }
                val cleanName = cleanCourseField(rawName)
                if (cleanName.isEmpty()) return@mapNotNull null
                val wArr = o.optJSONArray("weeks")
                val weeks = if (wArr != null) {
                    (0 until wArr.length()).map { wArr.getInt(it) }.filter { it in 1..MAX_WEEK }
                } else {
                    (1..MAX_WEEK).toList()
                }
                if (wArr != null && weeks.isEmpty()) {
                    dirtyFound = true
                    return@mapNotNull null
                }
                CourseItem(
                    name = cleanName,
                    room = cleanCourseField(o.optString("room")),
                    teacher = cleanCourseField(o.optString("teacher", "")),
                    dayOfWeek = o.optInt("day", 1).coerceIn(1, 7),
                    startSlot = o.optInt("slot", 1).coerceIn(1, 5),
                    weeks = weeks,
                    weekLabel = o.optString("weekLabel", "1-${MAX_WEEK}周"),
                    colorHex = o.optString("color", PALETTE[idx % PALETTE.size])
                )
            }
            val deduped = deduplicateCourses(list)
            if (dirtyFound || deduped.size != list.size) {
                if (deduped.isEmpty()) clearCourses(context) else saveCourses(context, deduped)
            }
            deduped
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun getCoursesForWeek(context: Context, week: Int): List<CourseItem> =
        getCourses(context).filter { it.weeks.isEmpty() || week in it.weeks }

    fun saveCourses(context: Context, list: List<CourseItem>) {
        val arr = JSONArray()
        deduplicateCourses(list).forEach { c ->
            arr.put(JSONObject().apply {
                put("name", cleanCourseField(c.name))
                put("room", cleanCourseField(c.room))
                put("teacher", cleanCourseField(c.teacher))
                put("day", c.dayOfWeek)
                put("slot", c.startSlot)
                put("weekLabel", c.weekLabel)
                put("color", c.colorHex)
                put("weeks", JSONArray(c.weeks))
            })
        }
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY_COURSES, arr.toString()).apply()
    }

    fun addCourse(context: Context, name: String, room: String, teacher: String, day: Int, slot: Int, weekExpr: String) {
        val cur = getCourses(context).toMutableList()
        val weeks = parseWeeksExpression(weekExpr)
        val color = PALETTE[cur.size % PALETTE.size]
        cur.add(
            CourseItem(
                cleanCourseField(name),
                cleanCourseField(room),
                cleanCourseField(teacher),
                day,
                slot,
                weeks,
                weekExpr.ifBlank { "1-20周" },
                color
            )
        )
        saveCourses(context, cur)
    }

    /**
     * 解析常见教务周次字符串，如 "4-15(周)"、"4-15(双周)"、"4-12,15(周)"、"1-15周(单)"
     */
    fun parseWeeksExpression(expr: String): List<Int> {
        if (expr.isBlank()) return (1..MAX_WEEK).toList()
        val oddOnly = expr.contains("单")
        val evenOnly = expr.contains("双")
        val result = linkedSetOf<Int>()
        val cleaned = expr
            .replace(Regex("\\[.*?\\]"), "")
            .replace("(单周)", "").replace("(双周)", "")
            .replace("（单周）", "").replace("（双周）", "")
            .replace("(周)", "").replace("（周）", "")
            .replace("(单)", "").replace("(双)", "")
            .replace("（单）", "").replace("（双）", "")
            .replace("周", "")
        val tokens = cleaned.split(",", "，", " ")
        for (tok in tokens) {
            val clean = tok.trim()
            if (clean.isEmpty()) continue
            val range = clean.split("-")
            if (range.size == 2) {
                val s = range[0].filter { it.isDigit() }.toIntOrNull()
                val e = range[1].filter { it.isDigit() }.toIntOrNull()
                if (s != null && e != null && s <= e) {
                    for (w in s..e.coerceAtMost(MAX_WEEK)) {
                        if (oddOnly && w % 2 == 0) continue
                        if (evenOnly && w % 2 != 0) continue
                        result.add(w)
                    }
                }
            } else {
                val single = clean.filter { it.isDigit() }.toIntOrNull()
                if (single != null && single in 1..MAX_WEEK) result.add(single)
            }
        }
        return result.toList()
    }

    fun getTodos(context: Context): MutableList<TodoItem> {
        val sp = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val raw = sp.getString(KEY_TODOS, null) ?: return mutableListOf(
            TodoItem("在官网进入教务「学期理论课表」自动同步全学期课程", "待同步", false),
            TodoItem("进入校园页选择宿舍楼栋与房号查询实时电量", "本周", false)
        )
        return try {
            val arr = JSONArray(raw)
            val list = (0 until arr.length()).mapNotNull {
                val o = arr.getJSONObject(it)
                val t = o.optString("title")
                TodoItem(t, o.optString("time"), o.optBoolean("done"))
            }.toMutableList()
            if (list.isEmpty()) {
                list.add(TodoItem("在官网进入教务「学期理论课表」自动同步全学期课程", "待同步", false))
            }
            list
        } catch (_: Exception) {
            mutableListOf()
        }
    }

    fun saveTodos(context: Context, list: List<TodoItem>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().apply {
                put("title", it.title)
                put("time", it.timeHint)
                put("done", it.done)
            })
        }
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY_TODOS, arr.toString()).apply()
    }

    fun slotStartHourMin(slot: Int): Pair<Int, Int> = when (slot) {
        1 -> 8 to 0
        2 -> 10 to 0
        3 -> 14 to 0
        4 -> 16 to 0
        else -> 19 to 0
    }

    fun slotTimeRange(slot: Int): String = when (slot) {
        1 -> "08:00 - 09:40"
        2 -> "10:00 - 11:40"
        3 -> "14:00 - 15:40"
        4 -> "16:00 - 18:35"
        else -> "19:00 - 21:35"
    }

    fun clearCourses(context: Context) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().remove(KEY_COURSES).apply()
    }

    fun deleteCourse(context: Context, target: CourseItem) {
        val list = getCourses(context).toMutableList()
        val idx = list.indexOfFirst {
            it.name == target.name &&
                it.dayOfWeek == target.dayOfWeek &&
                it.startSlot == target.startSlot &&
                it.weekLabel == target.weekLabel
        }
        if (idx >= 0) {
            list.removeAt(idx)
            saveCourses(context, list)
        }
    }
}
