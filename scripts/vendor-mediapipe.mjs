// AI 관절 인식(MediaPipe) 파일을 앱 안(www/vendor/mediapipe)에 넣습니다.
// 앱에 넣어 두면 인터넷이 없어도 AI 관절 추적이 동작합니다. 실패하면 앱은 인터넷(CDN)에서 받습니다.
import { cpSync, mkdirSync, existsSync, writeFileSync, statSync } from 'node:fs';
import { join } from 'node:path';

const out = 'www/vendor/mediapipe';
const pkg = 'node_modules/@mediapipe/tasks-vision';
const MODEL = 'https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_lite/float16/1/pose_landmarker_lite.task';

mkdirSync(join(out, 'wasm'), { recursive: true });
cpSync(join(pkg, 'vision_bundle.mjs'), join(out, 'vision_bundle.mjs'));
for (const f of ['vision_wasm_internal.js', 'vision_wasm_internal.wasm', 'vision_wasm_nosimd_internal.js', 'vision_wasm_nosimd_internal.wasm']) {
  cpSync(join(pkg, 'wasm', f), join(out, 'wasm', f));
}

const modelPath = join(out, 'pose_landmarker_lite.task');
if (!existsSync(modelPath)) {
  let ok = false;
  for (let i = 1; i <= 4 && !ok; i++) {
    try {
      const r = await fetch(MODEL);
      if (!r.ok) throw new Error('HTTP ' + r.status);
      const buf = Buffer.from(await r.arrayBuffer());
      if (buf.length < 1_000_000) throw new Error('파일이 너무 작아요: ' + buf.length);
      writeFileSync(modelPath, buf);
      ok = true;
    } catch (e) {
      console.warn(`모델 받기 ${i}번째 실패: ${e.message}`);
      await new Promise(r => setTimeout(r, 3000 * i));
    }
  }
  if (!ok) console.warn('::warning::AI 모델을 앱에 넣지 못했어요. 앱은 인터넷에서 모델을 받아 씁니다.');
}
// Full 모델: 저장소(native/mediapipe)에 넣어 둔 파일을 그대로 복사해요(www/vendor/mediapipe 는 저장소에서 빠지게 설정돼 있어요)
for (const f of ['pose_landmarker_full.task', 'LICENSE_pose_landmarker_full.txt']) {
  const src = join('native', 'mediapipe', f);
  if (existsSync(src)) cpSync(src, join(out, f));
  else console.warn(`::warning::${f} 가 native/mediapipe 에 없어요. 앱은 Lite 모델을 씁니다.`);
}
for (const f of ['vision_bundle.mjs', 'wasm/vision_wasm_internal.wasm', 'pose_landmarker_lite.task', 'pose_landmarker_full.task']) {
  const p = join(out, f);
  console.log(existsSync(p) ? `✓ ${f} (${(statSync(p).size / 1e6).toFixed(1)} MB)` : `✗ ${f} 없음`);
}
