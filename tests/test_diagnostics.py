"""0.9.9 diagnostics: report text helpers (problems, preview timeline, A/V coverage, size limit, logcat filter, share
file names) measured in a JVM, plus source guards: Copy/Share reachable at the top of the Export sheet and in the
Microphone sheet, Save diagnostics kept, a private read-only share provider, crash recording, version bump, and the
Preview playback logic left unchanged by the added logging."""
from pathlib import Path
import re, subprocess, tempfile, sys
root = Path(__file__).resolve().parents[1]
src = root / 'src/com/jammi/studio'
def check(ok, msg):
    if not ok: raise AssertionError(msg)

code = r'''package com.jammi.studio;
import java.util.*;
public class DiagTest{static void check(boolean ok,String m){if(!ok)throw new AssertionError(m);}
 static String line(String area,String event){return "{\"t\":1765108541207,\"area\":\""+area+"\",\"event\":\""+event+"\",\"name\":\"Take 6\"}";}
 public static void main(String[] a){
  // problems: the events that explain a failure on the phone
  for(String[] p:new String[][]{{"composition","player-error"},{"composition","player-setup-failed"},{"playback","failed"},{"playback","play-all-failed"},{"export","session-failed"},{"export","single-take-failed"},{"export","mix-failed"},{"app","crash"},{"composition","output-clock-stalled"},{"composition","video-file-missing"},{"composition","take-without-video"},{"encoder","timestamp-base-fallback"},{"camera","failed"},{"composition","single-review-error"},{"capture","register-failed"}})
   check(DiagText.isProblem(line(p[0],p[1])),"problem not detected: "+p[1]);
  for(String e:new String[]{"player-prepared","first-frame","review-open","review-closed","visuals","started","ended","visual-sync","diagnostics"})check(!DiagText.isProblem(line("composition",e)),"not a problem: "+e);
  check(!DiagText.isProblem("not json")&&!DiagText.isProblem(""),"garbage is not a problem");
  check("NaN".equals(DiagText.jsonSafe(Double.NaN))&&"Infinity".equals(DiagText.jsonSafe(Double.POSITIVE_INFINITY))&&"-Infinity".equals(DiagText.jsonSafe(Float.NEGATIVE_INFINITY))&&Double.valueOf(1.5).equals(DiagText.jsonSafe(1.5))&&"x".equals(DiagText.jsonSafe("x"))&&DiagText.jsonSafe(null)==null,"sync1: non-finite numbers become text (Android org.json refuses them and the event was lost)");
  // preview timeline: composition + playback + lifecycle, not capture details
  check(DiagText.isPreviewTimeline(line("composition","review-closed"))&&DiagText.isPreviewTimeline(line("playback","ended"))&&DiagText.isPreviewTimeline(line("app","pause"))&&DiagText.isPreviewTimeline(line("app","stop-all")),"timeline events");
  check(!DiagText.isPreviewTimeline(line("capture","summary"))&&!DiagText.isPreviewTimeline(line("app","diagnostics")),"timeline excludes unrelated events");
  List<String> log=new ArrayList<>();for(int i=0;i<100;i++)log.add(line("composition",i%10==0?"player-error":"visual-sync").replace("Take 6","T"+i));
  List<String> n=DiagText.newest(log,DiagText::isProblem,4);
  check(n.size()==4&&n.get(0).contains("T60")&&n.get(3).contains("T90"),"newest problems, oldest first: "+n);
  check(DiagText.count(log,DiagText::isProblem)==10,"problem count");
  // readable time
  check(DiagText.readable(line("app","start"),TimeZone.getTimeZone("UTC")).startsWith("12-07 11:55:41.207  {"),"readable UTC time: "+DiagText.readable(line("app","start"),TimeZone.getTimeZone("UTC")));
  check(DiagText.readable("plain",TimeZone.getTimeZone("UTC")).equals("plain"),"lines without time untouched");
  // A/V coverage with the preview/export formula videoTime = lead + (ms - offset) * scale
  String full=DiagText.syncSummary(0,800,1.0,10000,10900);
  check(full.contains("picture covers the whole take")&&full.contains("+0 ppm")&&!full.contains("NO PICTURE"),full);
  String early=DiagText.syncSummary(12,-300,1.0,10000,10000);
  check(early.contains("NO PICTURE for the first 300 ms")&&early.contains("+12 ms"),early);
  String late=DiagText.syncSummary(0,0,1.0,10000,9000);
  check(late.contains("NO PICTURE for the last 1000 ms"),late);
  String drift=DiagText.syncSummary(0,500,1.0001,10000,11000);
  check(drift.contains("+100 ppm")&&drift.contains("+1.0 ms over the take"),drift);
  check(DiagText.syncSummary(0,0,1,5000,0).contains("no picture"),"audio-only");
  // size limit: summary kept, newest whole log lines kept, marker present
  StringBuilder lg=new StringBuilder();for(int i=0;i<5000;i++)lg.append("line ").append(i).append(" ............................................\n");
  String head="===== Jammi diagnostics report =====\nsummary\n";
  check(DiagText.fit(head,"a\nb\n",1000).equals(head+"a\nb\n"),"small report unchanged");
  String cut=DiagText.fit(head,lg.toString(),20000);
  check(cut.length()<=20000,"fits: "+cut.length());check(cut.startsWith(head),"summary first");
  check(cut.endsWith("line 4999 ............................................\n"),"newest line kept");
  check(cut.contains("earlier characters of the log omitted"),"marker");
  String afterMarker=cut.substring(cut.indexOf("Share diagnostics for the full report …\n")+40);
  check(afterMarker.startsWith("line "),"only whole lines after the marker: "+afterMarker.substring(0,20));
  check(DiagText.fit(lg.toString(),"x",500).length()<=500,"oversized summary is truncated, never overflows");
  // stack traces with cause chain, bounded
  Exception e=new IllegalStateException("decoder died",new java.io.IOException("codec 0x80001001"));
  String st=DiagText.stack(e,3);
  check(st.startsWith("java.lang.IllegalStateException: decoder died | at ")&&st.contains("caused by: java.io.IOException: codec 0x80001001")&&st.split(" \\| at ").length<=7,st);
  // logcat filter (threadtime; 5- and 7-digit pids)
  check(DiagText.logcatRelevant("12-07 13:55:41.207  1234  1250 E SomeTag: boom"),"error line");
  check(DiagText.logcatRelevant("12-07 13:55:41.207 1234567 1234590 W Tag: warn"),"warning with long pid");
  check(DiagText.logcatRelevant("12-07 13:55:41.207  1234  1250 I MediaCodec: [c2.qti.avc.decoder] state"),"media info line");
  check(!DiagText.logcatRelevant("12-07 13:55:41.207  1234  1250 I ViewRootImpl: draw"),"unrelated info dropped");
  check(!DiagText.logcatRelevant("12-07 13:55:41.207  1234  1250 E JammiDiag: {...}"),"Jammi's own Diag lines are already in the report");
  // share provider names
  check(DiagText.safeReportName(DiagText.reportName(1765108541207L)),"generated name accepted");
  for(String bad:new String[]{null,"","session.json","../files/session.json","Jammi-diagnostics-1.txt/../x","Jammi-diagnostics-.txt","Jammi-diagnostics-12.txt.apk","jammi-diagnostics-1.txt"})check(!DiagText.safeReportName(bad),"rejected: "+bad);
  // share body
  check(DiagText.firstLines("a\nb\nc\n",100).equals("a\nb\nc\n"),"short body whole");
  String body=DiagText.firstLines(lg.toString(),3000);check(body.length()<=3100&&body.endsWith("(full report attached)\n"),"long body cut at a line");
  System.out.println("ok: problem detection, timeline, readable time, A/V coverage, size limit, stack traces, logcat filter, provider names");
 }}'''
with tempfile.TemporaryDirectory() as d:
    t = Path(d) / 'DiagTest.java'; t.write_text(code)
    subprocess.run(['java', '-jar', sys.argv[1], '-8', '-nowarn', '-d', d, str(t), str(src / 'DiagText.java')], check=True)
    subprocess.run(['java', '-cp', d, 'com.jammi.studio.DiagTest'], check=True)

# ---- source guards (Android UI and manifest cannot run in a JVM; the emulator E2E exercises them) ----
main = (src / 'MainActivity.java').read_text()
def body(name):
    i = main.index(name); return main[i:main.index('\n', i)]
export = body(' void exportSheet(){')
check(export.index('diagnosticsRow(box)') < export.index('"All takes together · MP4"'), '0.9.8 hid Save diagnostics below the take list; Copy/Share must sit at the top of the Export sheet')
check('"Save diagnostics · TXT"' in export and 'saveDiagnostics()' in export, 'Save diagnostics · TXT kept')
check('diagnosticsRow(box)' in body(' void microphoneSheet(){'), 'diagnostics reachable from the Microphone sheet (also opened from the Projects page)')
row = body(' void diagnosticsRow(')
check('"Copy diagnostics"' in row and '"Share diagnostics"' in row, 'two buttons')
check('ClipboardManager' in body(' void copyDiagnostics(') and 'DiagReport.build' in body(' void diagnostics(boolean clipboard'), 'copy uses the report')
share = body(' void shareDiagnostics(')
check('ACTION_SEND' in share and 'FLAG_GRANT_READ_URI_PERMISSION' in share and 'EXTRA_STREAM' in share, 'share grants one-time read access to the file')
check('new Thread(' in body(' void diagnostics(boolean clipboard'), 'report is built off the UI thread')
check('Diag.installCrashHandler()' in body(' public void onCreate('), 'uncaught exceptions are recorded')
for m in ['session-failed', 'single-take-failed', 'mix-failed', 'review-open', 'review-closed', 'review-refused', '"ended"', '"stop-all"', '"pause"', '"camera","failed"']:
    check(m in main, 'diagnostic event missing: ' + m)
man = (root / 'AndroidManifest.xml').read_text()
prov = re.search(r'<provider[^>]*DiagnosticsProvider[^>]*/>', man)
check(prov is not None, 'provider declared')
p = prov.group(0)
check('android:exported="false"' in p and 'android:grantUriPermissions="true"' in p and 'android:authorities="com.jammi.studio.diagnostics"' in p, 'private provider, URI grants only: ' + p)
qa = (root / 'qa/android/AndroidManifest.xml').read_text()
check('com.jammi.qa.diagnostics' in qa, 'QA harness has its own authority (two installs on one emulator)')
provider = (src / 'DiagnosticsProvider.java').read_text()
check('safeReportName' in provider and 'MODE_READ_ONLY' in provider and 'getPathSegments().size() != 1' in provider, 'provider serves only report files, read-only')
check(' package="com.jammi.studio"' in man, 'application id unchanged')
code_v = int(re.search(r'versionCode="(\d+)"', man).group(1)); name_v = re.search(r'versionName="([^"]+)"', man).group(1)
check(code_v >= 24, 'versionCode increases above 0.9.8 (23)')
check(('"Jammi ' + name_v + ' · Audio mode: "') in main.replace('\\n', '') and ('"version","' + name_v + '"') in main, 'in-app version strings match the manifest ' + name_v)
vis = (src / 'SessionVisuals.java').read_text()
check('>180)' in vis and '>700)' in vis and 'MediaPlayer.SEEK_CLOSEST' in vis and 'return true;}public void onSurfaceTextureUpdated' in vis, 'Preview sync thresholds unchanged by the added logging')
diag=(src/'Diag.java').read_text()
check('Object v = DiagText.jsonSafe(keyValues[i + 1]);' in diag and 'String line = line(System.currentTimeMillis(), area, event, keyValues);' in diag,'sync1: every Diag.log value passes DiagText.jsonSafe (NaN no longer drops the event)')
print('PASS: diagnostics report helpers (problems, timeline, A/V coverage, 120k clipboard limit, stack traces, logcat filter, provider names); Copy/Share at the top of Export and in Microphone; Save kept; private read-only provider; crash recording; version strings; preview logic unchanged')
