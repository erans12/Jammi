"""0.11 sprint P0: diagnostics files came out empty on the Redmi while the clipboard report was complete.
The report text was always built the same way; the delivery had no check at all: the folder-dialog copy never read
the stored file back, never logged its size, left an empty document behind on any error, lost the source file if
Android recreated the activity while the dialog was open, and Share deleted every older report at each share (a
target that reads late got nothing). Measured here in a JVM: the byte-by-byte read-back check, the stale-report rule
and the split of the log into this app session and earlier ones. Source guards pin the delivery paths."""
from pathlib import Path
import subprocess, tempfile, sys
root = Path(__file__).resolve().parents[1]
src = root / 'src/com/jammi/studio'
def check(ok, msg):
    if not ok: raise AssertionError(msg)

code = r'''package com.jammi.studio;
import java.io.*;import java.util.*;
public class SaveTest{static void check(boolean ok,String m){if(!ok)throw new AssertionError(m);}
 static FileCheck.Result cmp(byte[] a,byte[] b)throws IOException{return FileCheck.compare(new ByteArrayInputStream(a),new ByteArrayInputStream(b));}
 static InputStream trickle(byte[] b){return new InputStream(){int i=0;public int read(){return i<b.length?b[i++]&255:-1;}public int read(byte[] o,int off,int len){if(i>=b.length)return -1;int n=Math.min(len,1+(i%7));System.arraycopy(b,i,o,off,n);i+=n;return n;}};}
 public static void main(String[] x)throws Exception{
  byte[] report=new byte[300_000];new Random(7).nextBytes(report);
  // identical, also when the stored copy arrives in odd-sized pieces (a provider pipe)
  check(cmp(report,report.clone()).same()&&cmp(report,report.clone()).problem()==null,"identical copy accepted");
  check(FileCheck.compare(new ByteArrayInputStream(report),trickle(report)).same(),"identical copy read in small pieces accepted");
  // the device symptom: an empty file must never count as saved
  FileCheck.Result empty=cmp(report,new byte[0]);
  check(!empty.same()&&empty.storedBytes==0&&empty.problem().contains("empty")&&empty.problem().contains("300000"),"empty file rejected: "+empty.problem());
  FileCheck.Result shorter=cmp(report,Arrays.copyOf(report,1000));
  check(!shorter.same()&&shorter.problem().contains("1000 of 300000"),"partial file rejected: "+shorter.problem());
  byte[] longer=Arrays.copyOf(report,report.length+50);
  check(!cmp(report,longer).same(),"leftover tail of an older file rejected (not truncated)");
  byte[] changed=report.clone();changed[123456]^=1;
  FileCheck.Result d=cmp(report,changed);
  check(!d.same()&&d.firstDifference==123456&&d.problem().contains("123456"),"changed byte found: "+d.firstDifference);
  // share: keep the newest reports for late readers, remove anything else
  List<String> names=Arrays.asList("Jammi-diagnostics-100.txt","Jammi-diagnostics-400.txt","junk.txt","Jammi-diagnostics-300.txt","Jammi-diagnostics-200.txt");
  List<String> stale=DiagText.staleReports(names,3);
  check(stale.size()==2&&stale.contains("junk.txt")&&stale.contains("Jammi-diagnostics-100.txt"),"stale reports: "+stale);
  check(DiagText.staleReports(Arrays.asList("Jammi-diagnostics-5.txt"),3).isEmpty(),"a single report stays");
  // this app session vs earlier sessions
  List<String> log=new ArrayList<>();
  log.add("{\"t\":1796644524855,\"area\":\"app\",\"event\":\"start\"}");log.add("{\"t\":1796644524900,\"area\":\"composition\",\"event\":\"player-error\"}");
  log.add("{\"t\":1797437150266,\"area\":\"app\",\"event\":\"start\"}");log.add("{\"t\":1797437150426,\"area\":\"app\",\"event\":\"resume\"}");
  check(DiagText.sessionStart(log)==2,"current session starts at the last app start");
  check(DiagText.count(log.subList(2,4),DiagText::isProblem)==0&&DiagText.count(log.subList(0,2),DiagText::isProblem)==1,"old player error is history, not this session");
  check(DiagText.sessionStart(Arrays.asList("{\"area\":\"capture\",\"event\":\"summary\"}"))==0,"no start event: whole log is current");
  check(DiagText.savedName(1797437858040L,TimeZone.getTimeZone("Asia/Jerusalem")).equals("Jammi-diagnostics-20261216-181738.txt"),"saved name: "+DiagText.savedName(1797437858040L,TimeZone.getTimeZone("Asia/Jerusalem")));
  System.out.println("ok: read-back check (empty/partial/longer/changed rejected), stale reports, session split, file name");
 }}'''
with tempfile.TemporaryDirectory() as d:
    t = Path(d) / 'SaveTest.java'; t.write_text(code)
    subprocess.run(['java', '-jar', sys.argv[1], '-8', '-nowarn', '-d', d, str(t), str(src / 'DiagText.java'), str(src / 'FileCheck.java')], check=True)
    subprocess.run(['java', '-cp', d, 'com.jammi.studio.SaveTest'], check=True)

main = (src / 'MainActivity.java').read_text()
def body(name):
    i = main.index(name); return main[i:main.index('\n', i)]
save = body(' void saveDiagnostics(')
check('saveToDownloads(f,"text/plain"' in save, 'Save diagnostics writes into Downloads/Jammi without a folder dialog')
check('ACTION_CREATE_DOCUMENT' in save and 'failure==null' in save, 'the folder dialog remains only as fallback when Downloads refuses')
dl = body(' void saveToDownloads(')
check('MediaStore.Downloads' in dl and 'writeVerified(file,uri' in dl and 'cr.delete(uri' in dl and 'IS_PENDING,0' in dl, 'Downloads save is verified and a bad copy is removed')
wv = body(' String writeVerified(')
check('FileCheck.compare' in wv and '"wt"' in wv and 'sync()' in wv and 'source missing' in wv and '"readBack"' in wv, 'copy truncates, syncs, reads back every byte and logs the result')
res = body(' @Override protected void onActivityResult(')
check('writeVerified(source,destination' in res and 'deleteDocument' in res and '"save-dialog"' in res, 'folder-dialog saves are verified, logged, and an empty document is removed on failure')
check('openOutputStream(destination)' not in res, 'the unchecked copy of 0.9.x-0.11 design8b is gone')
check('putString("pendingExport"' in body(' @Override protected void onSaveInstanceState(') and 'getString("pendingExport")' in body(' @Override public void onCreate('), 'the file being saved survives an activity recreation')
share = body(' void shareDiagnostics(')
check('DiagText.staleReports(' in share and 'for(File o:old)o.delete()' not in share, 'Share keeps the newest reports for late readers')
prov = (src / 'DiagnosticsProvider.java').read_text()
check('logAccess("open"' in prov and 'logAccess("query"' in prov and 'getCallingPackage()' in prov, 'provider logs which app read which report and its size')
rep = (src / 'DiagReport.java').read_text()
check('DiagText.sessionStart(log)' in rep and 'Problems from earlier app sessions' in rep and 'Jammi diagnostics log (this app session' in rep, 'report separates this app session from earlier ones')
check('return clipboard ? DiagText.fit(h.toString(), tail.toString(), CLIPBOARD_CHARS) : h + tail.toString();' in rep, 'the file report stays untruncated; only the clipboard copy is shortened')
print('PASS: diagnostics delivery verified byte by byte (empty/partial files rejected), logged, removed on failure; Downloads save; late share readers; session split')
