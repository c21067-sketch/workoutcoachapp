// 헬스 커넥트 플러그인(@capgo/capacitor-health)을 이 앱에 맞게 두 군데 고칩니다.
// ① 운동 기록의 '기록 방식' 값을 앱에 넘기기(0 모름, 1 직접 시작, 2 자동 감지, 3 손으로 입력).
//    앱(index.html)은 이 값이 2면 자동 감지 기록으로 보고 목록에서 뺍니다.
// ② 운동의 거리·칼로리를 그 운동을 기록한 앱(예: 가민 커넥트)의 값으로 먼저 읽기.
//    원래 플러그인은 운동 시간대의 거리를 모든 앱에서 모아 합치는데, 이때 헬스 커넥트가
//    우선순위가 높은 앱(예: 삼성 헬스의 휴대폰 걸음 거리)을 골라 써서 가민 운동 거리가 훨씬 짧게 나왔어요.
//    그 앱의 값이 없을 때만 예전처럼 모든 앱의 값을 씁니다.
import { readFileSync, writeFileSync, copyFileSync } from 'node:fs';

const f = 'node_modules/@capgo/capacitor-health/android/src/main/java/app/capgo/plugin/health/HealthManager.kt';
let s = readFileSync(f, 'utf8');
const once = (label, done, anchor, replacement) => {
  if (s.includes(done)) { console.log(`${label}: 이미 고쳐져 있어요`); return; }
  const n = s.split(anchor).length - 1;
  if (n !== 1) {
    console.error(`${label}: 고칠 위치를 찾지 못했어요(${n}곳). 플러그인 버전이 바뀌었는지 확인하세요.`);
    process.exit(1);
  }
  s = s.replace(anchor, replacement);
  console.log(`${label}: 고쳤어요`);
};

// ①
once('기록 방식 값',
  'payload.put("recordingMethod"',
  'payload.put("platformId", session.metadata.id)',
  'payload.put("platformId", session.metadata.id)\n        payload.put("recordingMethod", session.metadata.recordingMethod)');

// ②
const oldAgg = `            val result = client.aggregate(aggregateRequest)
            distanceAggregate = result[DistanceRecord.DISTANCE_TOTAL]?.inMeters
            caloriesAggregate = result[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL]?.inKilocalories`;
const newAgg = `            // 운동을 기록한 앱의 값을 먼저 씁니다(다른 앱의 걸음 거리가 대신 들어오지 않게)
            try {
                val own = client.aggregate(
                    AggregateRequest(
                        metrics = setOf(
                            DistanceRecord.DISTANCE_TOTAL,
                            ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL
                        ),
                        timeRangeFilter = timeRange,
                        dataOriginFilter = setOf(session.metadata.dataOrigin)
                    )
                )
                distanceAggregate = own[DistanceRecord.DISTANCE_TOTAL]?.inMeters?.takeIf { it > 0.0 }
                caloriesAggregate = own[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL]?.inKilocalories?.takeIf { it > 0.0 }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.d("HealthManager", "Own-origin workout aggregation failed: \${e.message}", e)
            }
            if (distanceAggregate == null || caloriesAggregate == null) {
                val result = client.aggregate(aggregateRequest)
                if (distanceAggregate == null) distanceAggregate = result[DistanceRecord.DISTANCE_TOTAL]?.inMeters
                if (caloriesAggregate == null) caloriesAggregate = result[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL]?.inKilocalories
            }`;
once('거리·칼로리 출처', 'Own-origin workout aggregation failed', oldAgg, newAgg);

// ③ 운동 거리는 헬스 커넥트의 '합계'(aggregate)를 쓰지 않고 원본을 직접 읽어 고르기.
//    합계는 헬스 커넥트가 앱 우선순위로 겹치는 기록을 먼저 걸러 내서, 앱을 지정해도
//    가민이 쓴 거리가 빠지고 휴대폰 걸음 거리(러닝머신 0.26km, 자전거 0.73km 같은 값)만 남았어요.
//    고르는 순서
//      1) 운동 기록 안의 랩(lap) 거리 합계
//      2) 운동을 기록한 앱이 쓴 거리 기록 중 시작·끝이 운동과 거의 같은 것(가장 큰 값)
//      3) 운동을 기록한 앱이 쓴 거리 기록을 운동 시간과 겹치는 만큼 더한 값
//      4) 다른 앱이 쓴 거리 기록 중 시작·끝이 운동과 거의 같은 것(가장 큰 값)
//    넷 다 없으면 거리를 비워 둡니다. 다른 앱(휴대폰)의 걸음 거리는 그 운동의 거리가 아니에요.
once('거리 원본 읽기',
  'pickWorkoutDistance(',
  `        if (caloriesAggregate == null) {
            try {
                val fallbackRequest`,
  `        try {
            distanceAggregate = pickWorkoutDistance(client, session)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.d("HealthManager", "Raw workout distance read failed: \${e.message}", e)
        }

        if (caloriesAggregate == null) {
            try {
                val fallbackRequest`);

once('거리 원본 읽기 함수',
  'private suspend fun pickWorkoutDistance',
  `    private data class WorkoutAggregatedData(`,
  `    private suspend fun pickWorkoutDistance(
        client: HealthConnectClient,
        session: ExerciseSessionRecord
    ): Double? {
        val s0 = session.startTime
        val s1 = session.endTime
        if (!s1.isAfter(s0)) return null

        var lapSum = 0.0
        for (lap in session.laps) {
            val m = lap.length?.inMeters ?: continue
            if (m > 0.0) lapSum += m
        }
        if (lapSum > 0.0) return lapSum

        val pad = Duration.ofMinutes(10)
        val recs = mutableListOf<DistanceRecord>()
        var token: String? = null
        var pages = 0
        do {
            val resp = client.readRecords(
                ReadRecordsRequest(
                    recordType = DistanceRecord::class,
                    timeRangeFilter = TimeRangeFilter.between(s0.minus(pad), s1.plus(pad)),
                    pageSize = 1000,
                    pageToken = token
                )
            )
            recs.addAll(resp.records)
            token = resp.pageToken
            pages++
        } while (!token.isNullOrEmpty() && pages < 10)
        if (recs.isEmpty()) return null

        val ownPkg = session.metadata.dataOrigin.packageName
        val tol = Duration.ofMinutes(5).toMillis()
        var ownMatch = 0.0
        var otherMatch = 0.0
        var ownSum = 0.0
        for (r in recs) {
            val m = r.distance.inMeters
            if (m <= 0.0) continue
            val own = r.metadata.dataOrigin.packageName == ownPkg
            val ds = kotlin.math.abs(Duration.between(s0, r.startTime).toMillis())
            val de = kotlin.math.abs(Duration.between(s1, r.endTime).toMillis())
            if (ds <= tol && de <= tol) {
                if (own) { if (m > ownMatch) ownMatch = m } else { if (m > otherMatch) otherMatch = m }
            }
            if (own) {
                val a = if (r.startTime.isAfter(s0)) r.startTime else s0
                val b = if (r.endTime.isBefore(s1)) r.endTime else s1
                val ov = Duration.between(a, b).toMillis()
                if (ov > 0L) {
                    val len = Duration.between(r.startTime, r.endTime).toMillis()
                    ownSum += if (len > 0L) m * ov.toDouble() / len.toDouble() else m
                }
            }
        }
        if (ownMatch > 0.0) return ownMatch
        if (ownSum > 0.0) return ownSum
        if (otherMatch > 0.0) return otherMatch
        return null
    }

    private data class WorkoutAggregatedData(`);

writeFileSync(f, s);

// ③ 새벽 동기화: 앱이 꺼져 있을 때 헬스 커넥트를 읽는 코틀린 파일을 플러그인 안에 넣어요(같은 라이브러리를 씀)
copyFileSync(new URL('../native/health-kt/DawnRead.kt', import.meta.url), 'node_modules/@capgo/capacitor-health/android/src/main/java/app/capgo/plugin/health/DawnRead.kt');
console.log('새벽 동기화 읽기 파일: 넣었어요');
