// 헬스 커넥트 플러그인(@capgo/capacitor-health)을 이 앱에 맞게 두 군데 고칩니다.
// ① 운동 기록의 '기록 방식' 값을 앱에 넘기기(0 모름, 1 직접 시작, 2 자동 감지, 3 손으로 입력).
//    앱(index.html)은 이 값이 2면 자동 감지 기록으로 보고 목록에서 뺍니다.
// ② 운동의 거리·칼로리를 그 운동을 기록한 앱(예: 가민 커넥트)의 값으로 먼저 읽기.
//    원래 플러그인은 운동 시간대의 거리를 모든 앱에서 모아 합치는데, 이때 헬스 커넥트가
//    우선순위가 높은 앱(예: 삼성 헬스의 휴대폰 걸음 거리)을 골라 써서 가민 운동 거리가 훨씬 짧게 나왔어요.
//    그 앱의 값이 없을 때만 예전처럼 모든 앱의 값을 씁니다.
import { readFileSync, writeFileSync } from 'node:fs';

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

writeFileSync(f, s);
