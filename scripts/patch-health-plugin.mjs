// 헬스 커넥트 플러그인(@capgo/capacitor-health)이 운동 기록의 '기록 방식' 값을 앱에 넘기도록 고칩니다.
// 값: 0 모름, 1 직접 시작한 기록, 2 자동 감지 기록, 3 손으로 입력한 기록.
// 앱(index.html)은 이 값이 2면 자동 감지 기록으로 보고 목록에서 뺍니다. 값이 없으면 다른 기준으로 판단해요.
import { readFileSync, writeFileSync } from 'node:fs';

const f = 'node_modules/@capgo/capacitor-health/android/src/main/java/app/capgo/plugin/health/HealthManager.kt';
const anchor = 'payload.put("platformId", session.metadata.id)';
const add = '\n        payload.put("recordingMethod", session.metadata.recordingMethod)';

let s = readFileSync(f, 'utf8');
if (s.includes('payload.put("recordingMethod"')) {
  console.log('이미 고쳐져 있어요');
} else {
  const n = s.split(anchor).length - 1;
  if (n !== 1) {
    console.error(`고칠 위치를 찾지 못했어요(${n}곳). 플러그인 버전이 바뀌었는지 확인하세요.`);
    process.exit(1);
  }
  s = s.replace(anchor, anchor + add);
  writeFileSync(f, s);
  console.log('운동 기록에 recordingMethod 값을 넣도록 고쳤어요');
}
