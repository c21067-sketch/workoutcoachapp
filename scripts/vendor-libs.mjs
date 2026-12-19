// 지도(Leaflet)·그래프(Chart.js) 라이브러리와 글꼴(Pretendard)을 앱 안(www/vendor)에 넣습니다.
// 앱에 넣어 두면 인터넷이 없어도 지도·그래프·글꼴이 그대로 보입니다. 앱은 vendor/ 사본을 먼저 쓰고, 없으면 인터넷(CDN)에서 받습니다.
// 글꼴은 앱이 이미 쓰고 있는 것과 같은 곳(jsDelivr의 orioncactus/pretendard v1.3.9, SIL 오픈 폰트 라이선스)에서 받습니다.
import { cpSync, mkdirSync, existsSync, writeFileSync, statSync } from 'node:fs';
import { join } from 'node:path';

const out = 'www/vendor';
mkdirSync(join(out, 'images'), { recursive: true });
mkdirSync(join(out, 'fonts'), { recursive: true });

const copies = [
  ['www/chart.umd.js', 'chart.umd.js'],
  ['www/leaflet.css', 'leaflet.css'],
  ['leaflet.js', 'leaflet.js'],
  ['layers.png', 'images/layers.png'],
  ['layers-2x.png', 'images/layers-2x.png'],
  ['marker-icon.png', 'images/marker-icon.png'],
  ['marker-icon-2x.png', 'images/marker-icon-2x.png'],
  ['marker-shadow.png', 'images/marker-shadow.png'],
];
for (const [from, to] of copies) {
  const dest = join(out, to);
  if (existsSync(dest)) continue; // 저장소에 이미 들어 있으면 그대로 씀
  if (existsSync(from)) cpSync(from, dest);
  else console.warn(`::warning::${from} 파일이 없어 앱 안에 넣지 못했어요. 앱은 인터넷에서 받아 씁니다.`);
}

const FONTS = [
  'https://cdn.jsdelivr.net/npm/pretendard@1.3.9/dist/web/variable/woff2/PretendardVariable.woff2',
  'https://cdn.jsdelivr.net/gh/orioncactus/pretendard@v1.3.9/packages/pretendard/dist/web/variable/woff2/PretendardVariable.woff2',
  'https://unpkg.com/pretendard@1.3.9/dist/web/variable/woff2/PretendardVariable.woff2',
];
const fontPath = join(out, 'fonts', 'PretendardVariable.woff2');
if (!existsSync(fontPath)) {
  let ok = false;
  for (let i = 1; i <= 6 && !ok; i++) {
    const FONT = FONTS[(i - 1) % FONTS.length];
    try {
      const r = await fetch(FONT);
      if (!r.ok) throw new Error('HTTP ' + r.status);
      const buf = Buffer.from(await r.arrayBuffer());
      if (buf.length < 500_000 || buf.subarray(0, 4).toString('latin1') !== 'wOF2') throw new Error('글꼴 파일이 아니에요: ' + buf.length);
      writeFileSync(fontPath, buf);
      ok = true;
    } catch (e) {
      console.warn(`글꼴 받기 ${i}번째 실패 (${FONT}): ${e.message}`);
      await new Promise(r => setTimeout(r, 1500 * i));
    }
  }
  if (!ok) console.warn('::warning::글꼴을 앱에 넣지 못했어요. 앱은 인터넷에서 글꼴을 받아 쓰고, 오프라인에서는 휴대폰 글꼴로 보여요.');
}
for (const f of ['chart.umd.js', 'leaflet.js', 'leaflet.css', 'fonts/PretendardVariable.woff2']) {
  const p = join(out, f);
  console.log(existsSync(p) ? `✓ ${f} (${(statSync(p).size / 1e6).toFixed(2)} MB)` : `✗ ${f} 없음`);
}
