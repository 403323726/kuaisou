package com.meadow.tools.service

/**
 * 只记录“前台应用包名”的轻量追踪器（不读取任何页面内容/无障碍节点）。
 * 用途：在“框选 OCR 区域”时把上一个正在使用的 App（如答题应用）切回前台，
 * 因为 moveTaskToBack() 只能退回任务栈上一层，从桌面启动本 App 时会退回桌面。
 */
object ForegroundTracker {
    private val lock = Any()
    private val mru = ArrayDeque<String>()

    @Volatile private var homePackages: Set<String> = emptySet()
    @Volatile private var selfActivity: String? = null

    fun setHomePackages(pkgs: Set<String>) {
        homePackages = pkgs
    }

    fun isHomePackage(pkg: String): Boolean = homePackages.contains(pkg)

    fun record(pkg: String) {
        if (pkg.isEmpty()) return
        synchronized(lock) {
            mru.remove(pkg)
            mru.addFirst(pkg)
            while (mru.size > 8) mru.removeLast()
        }
    }

    /** Records the foreground component of OUR app (activity class, e.g. .MainActivity). */
    fun recordSelfActivity(className: String?) {
        selfActivity = className
    }

    fun currentSelfActivity(): String? = selfActivity

    /**
     * True when the foreground is one of OUR screens that must never be OCR'd.
     * The Activity class package is the namespace, so it does not change when a build
     * type adds an applicationId suffix (e.g. the debug `.debug` package).
     */
    fun isSelfUiScreen(): Boolean = selfActivity?.endsWith(".MainActivity") == true

    /** 最近使用过的、可尝试切回前台的候选包名（已排除自己、桌面与 SystemUI）。 */
    fun recentCandidates(selfPkg: String): List<String> = synchronized(lock) {
        mru.filter { it != selfPkg && it != "com.android.systemui" && !homePackages.contains(it) }
    }

    fun clear() = synchronized(lock) { mru.clear(); selfActivity = null }
}