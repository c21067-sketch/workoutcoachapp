package app.capgo.plugin.health

// 운동 코치 앱이 덧붙인 파일(scripts/patch-health-plugin.mjs가 넣어요).
// 앱이 꺼져 있을 때(새벽 알람·주기 작업) 헬스 커넥트에서 어젯밤 수면·HRV·안정시 심박과
// 새 운동을 읽어 JSON 글로 돌려줍니다. 앱 쪽 자바 코드(kr.workoutcoach.app.dawn)가 부릅니다.

import android.content.Context
import android.content.Intent
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

fun interface DawnCallback {
    fun done(json: String)
}

object DawnRead {
    const val BG_PERMISSION = "android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun client(ctx: Context): HealthConnectClient? = try {
        if (HealthConnectClient.getSdkStatus(ctx) == HealthConnectClient.SDK_AVAILABLE) HealthConnectClient.getOrCreate(ctx) else null
    } catch (e: Throwable) {
        null
    }

    /** 백그라운드 읽기 권한을 묻는 헬스 커넥트 화면 */
    // 데이터 읽기 권한을 함께 넣어요. 백그라운드 권한만 따로 물으면 일부 휴대폰에서 창이 뜨지 않고 바로 닫혀요.
    @JvmStatic
    fun permissionIntent(ctx: Context): Intent =
        PermissionController.createRequestPermissionResultContract().createIntent(
            ctx,
            setOf(
                HealthPermission.getReadPermission(SleepSessionRecord::class),
                HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class),
                HealthPermission.getReadPermission(RestingHeartRateRecord::class),
                HealthPermission.getReadPermission(ExerciseSessionRecord::class),
                BG_PERMISSION
            )
        )

    /** 헬스 커넥트의 '이 앱 권한' 화면(안드로이드 14 이상), 아니면 헬스 커넥트 설정 첫 화면 */
    @JvmStatic
    fun settingsIntent(ctx: Context, appPage: Boolean): Intent =
        if (appPage && android.os.Build.VERSION.SDK_INT >= 34)
            Intent("android.health.connect.action.MANAGE_HEALTH_PERMISSIONS").putExtra(Intent.EXTRA_PACKAGE_NAME, ctx.packageName)
        else Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS)

    /** 헬스 커넥트·기능·권한 상태 */
    @JvmStatic
    fun status(ctx: Context, cb: DawnCallback) {
        scope.launch {
            val o = JSONObject()
            try {
                val c = client(ctx)
                o.put("hc", c != null)
                if (c != null) {
                    val feat = try {
                        c.features.getFeatureStatus(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_IN_BACKGROUND) ==
                            HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
                    } catch (e: Throwable) {
                        false
                    }
                    o.put("feature", feat)
                    val g = c.permissionController.getGrantedPermissions()
                    o.put("bg", g.contains(BG_PERMISSION))
                    o.put("sleep", g.contains(HealthPermission.getReadPermission(SleepSessionRecord::class)))
                    o.put("hrv", g.contains(HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class)))
                    o.put("rhr", g.contains(HealthPermission.getReadPermission(RestingHeartRateRecord::class)))
                    o.put("exercise", g.contains(HealthPermission.getReadPermission(ExerciseSessionRecord::class)))
                }
            } catch (e: Throwable) {
                o.put("err", (e.message ?: e.toString()).take(160))
            }
            cb.done(o.toString())
        }
    }

    /** 이 앱이 받은 헬스 커넥트 권한을 모두 거둬요(연결 해제). 헬스 커넥트·삼성 헬스에 있는 데이터는 그대로예요. */
    @JvmStatic
    fun revokeAll(ctx: Context, cb: DawnCallback) {
        scope.launch {
            val o = JSONObject()
            try {
                val c = client(ctx)
                if (c != null) {
                    c.permissionController.revokeAllPermissions()
                    o.put("ok", true)
                } else o.put("ok", false).put("err", "헬스 커넥트를 쓸 수 없어요")
            } catch (e: Throwable) {
                o.put("ok", false)
                o.put("err", (e.message ?: e.toString()).take(160))
            }
            cb.done(o.toString())
        }
    }

    /** 어젯밤 수면(분) · 오늘 새벽 HRV 평균 · 오늘 안정시 심박(최솟값) */
    @JvmStatic
    fun readNight(ctx: Context, cb: DawnCallback) {
        scope.launch {
            val o = JSONObject()
            val errs = JSONArray()
            try {
                withTimeout(8000) {
                    val c = client(ctx) ?: throw IllegalStateException("헬스 커넥트를 쓸 수 없어요")
                    val zone = ZoneId.systemDefault()
                    val today = LocalDate.now(zone)
                    val t0 = today.atStartOfDay(zone).toInstant()
                    val now = Instant.now()
                    o.put("day", today.toString())
                    try {
                        val sl = c.readRecords(
                            ReadRecordsRequest(SleepSessionRecord::class, TimeRangeFilter.between(t0.minus(Duration.ofHours(12)), now))
                        ).records
                        val by = HashMap<String, Long>()
                        val awake = setOf(
                            SleepSessionRecord.STAGE_TYPE_AWAKE,
                            SleepSessionRecord.STAGE_TYPE_OUT_OF_BED,
                            SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED
                        )
                        for (s in sl) {
                            // 어제 저녁 9시 전에 끝난 잠(낮잠)은 빼요
                            if (s.endTime.isBefore(t0.minus(Duration.ofHours(3)))) continue
                            val src = s.metadata.dataOrigin.packageName
                            var sec = 0L
                            if (s.stages.isNotEmpty()) {
                                for (g in s.stages) if (g.stage !in awake) sec += Duration.between(g.startTime, g.endTime).seconds
                            } else {
                                sec = Duration.between(s.startTime, s.endTime).seconds
                            }
                            by[src] = (by[src] ?: 0L) + sec
                        }
                        val best = by.values.maxOrNull() ?: 0L
                        if (best >= 20 * 60) o.put("sleepMin", best / 60)
                    } catch (e: Throwable) {
                        errs.put("sleep")
                    }
                    try {
                        val hv = c.readRecords(
                            ReadRecordsRequest(HeartRateVariabilityRmssdRecord::class, TimeRangeFilter.between(t0, now))
                        ).records
                        val early = hv.filter { it.time.atZone(zone).hour < 10 }
                        val vals = (if (early.isNotEmpty()) early else hv).map { it.heartRateVariabilityMillis }.filter { it in 3.0..300.0 }
                        if (vals.isNotEmpty()) o.put("hrv", vals.average())
                    } catch (e: Throwable) {
                        errs.put("hrv")
                    }
                    try {
                        val rh = c.readRecords(
                            ReadRecordsRequest(RestingHeartRateRecord::class, TimeRangeFilter.between(t0, now))
                        ).records.map { it.beatsPerMinute }.filter { it in 25L..140L }
                        if (rh.isNotEmpty()) o.put("rhr", rh.minOrNull())
                    } catch (e: Throwable) {
                        errs.put("rhr")
                    }
                }
            } catch (e: Throwable) {
                o.put("err", (e.message ?: e.toString()).take(160))
            }
            if (errs.length() > 0) o.put("fail", errs)
            cb.done(o.toString())
        }
    }

    /** sinceMs 뒤에 끝난 운동(자동 감지 기록은 빼요). 최근 것부터 */
    @JvmStatic
    fun readSessions(ctx: Context, sinceMs: Long, cb: DawnCallback) {
        scope.launch {
            val o = JSONObject()
            val arr = JSONArray()
            try {
                withTimeout(8000) {
                    val c = client(ctx) ?: throw IllegalStateException("헬스 커넥트를 쓸 수 없어요")
                    val since = Instant.ofEpochMilli(sinceMs)
                    val list = c.readRecords(
                        ReadRecordsRequest(ExerciseSessionRecord::class, TimeRangeFilter.between(since.minus(Duration.ofHours(12)), Instant.now()))
                    ).records
                    list.filter { it.endTime.isAfter(since) && it.metadata.recordingMethod != Metadata.RECORDING_METHOD_AUTOMATICALLY_RECORDED }
                        .sortedByDescending { it.endTime }
                        .forEach { s ->
                            val x = JSONObject()
                            x.put("id", s.metadata.id)
                            x.put("start", s.startTime.toEpochMilli())
                            x.put("end", s.endTime.toEpochMilli())
                            x.put("title", s.title ?: "")
                            x.put("type", WorkoutType.toWorkoutTypeString(s.exerciseType))
                            x.put("src", s.metadata.dataOrigin.packageName)
                            arr.put(x)
                        }
                }
            } catch (e: Throwable) {
                o.put("err", (e.message ?: e.toString()).take(160))
            }
            o.put("list", arr)
            cb.done(o.toString())
        }
    }
}
