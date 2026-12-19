// 홈 화면 위젯(오늘의 코치 4×2, 컨디션 2×2, 건강 지표 4개 2×2)을 `npx cap add android`로 만든 안드로이드 프로젝트에 넣습니다.
// · native/android/java → android/app/src/main/java (위젯 그리기, 앱 내부 플러그인 CoachWidget, MainActivity)
// · native/android/res  → android/app/src/main/res  (레이아웃·색·위젯 정보)
// · AndroidManifest.xml 에 위젯 두 개(receiver)를 등록합니다.
// 웹판(www)에는 손대지 않습니다.
import { cpSync, existsSync, readFileSync, writeFileSync, readdirSync, statSync } from 'node:fs';
import { join } from 'node:path';

const ROOT = new URL('..', import.meta.url).pathname;
const SRC = join(ROOT, 'native/android');
const MAIN = join(ROOT, 'android/app/src/main');
const PKG_DIR = join(MAIN, 'java/kr/workoutcoach/app');
const MANIFEST = join(MAIN, 'AndroidManifest.xml');

function fail(m) { console.error('위젯 넣기 실패: ' + m); process.exit(1); }
if (!existsSync(MANIFEST)) fail('android 프로젝트가 없어요. 먼저 npx cap add android 를 실행하세요.');

const mainAct = join(PKG_DIR, 'MainActivity.java');
if (!existsSync(mainAct)) fail('MainActivity.java 를 찾지 못했어요: ' + mainAct);
const cur = readFileSync(mainAct, 'utf8');
if (!/class MainActivity extends BridgeActivity/.test(cur)) fail('MainActivity 모양이 예상과 달라요.');

cpSync(join(SRC, 'java'), join(MAIN, 'java'), { recursive: true, force: true });
cpSync(join(SRC, 'res'), join(MAIN, 'res'), { recursive: true, force: true });

let m = readFileSync(MANIFEST, 'utf8');
const rec = (cls, info, label) => `
        <receiver
            android:name=".widget.${cls}"
            android:exported="true"
            android:label="@string/${label}">
            <intent-filter>
                <action android:name="android.appwidget.action.APPWIDGET_UPDATE" />
            </intent-filter>
            <meta-data
                android:name="android.appwidget.provider"
                android:resource="@xml/${info}" />
        </receiver>`;
if (!m.includes('.widget.CoachWidgetQuad')) {
  const add = rec('CoachWidgetWide', 'cw_wide_info', 'cw_wide_label') + rec('CoachWidgetSmall', 'cw_small_info', 'cw_small_label') + rec('CoachWidgetQuad', 'cw_quad_info', 'cw_quad_label') + '\n    ';
  if (!m.includes('</application>')) fail('AndroidManifest 에 </application> 이 없어요.');
  m = m.replace('</application>', add + '</application>');
  writeFileSync(MANIFEST, m);
}

const list = d => readdirSync(d).flatMap(f => { const p = join(d, f); return statSync(p).isDirectory() ? list(p) : [p]; });
console.log('넣은 파일:');
for (const f of list(SRC)) console.log('  ' + f.slice(SRC.length + 1));
console.log('MainActivity:\n' + readFileSync(mainAct, 'utf8'));
console.log('AndroidManifest 위젯 등록:', (m.match(/\.widget\.CoachWidget\w+/g) || []).join(', '));
