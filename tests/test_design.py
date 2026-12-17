# 0.11 minimal UI (Jammi_Claude_handoff.md): static guards for the redesign rules that must hold in code.
# Runtime checks (sheets change no values, 48 dp targets, labels, screenshots at 360/390 dp and large fonts) are in
# qa/android/Workflow.java mode "design".
import re,sys
from pathlib import Path
root=Path(__file__).resolve().parents[1];main=(root/'src/com/jammi/studio/MainActivity.java').read_text()
def body(sig):
    i=main.index(sig);m=re.compile(r'\n [^ ]').search(main,i+1);return main[i:m.start() if m else len(main)]
fails=[]
def check(c,m):
    if not c:fails.append(m)
# palette from the handoff
for v in ['BG=0xfff8f8f7','INK=0xff171719','MUTED=0xff686870','LINE=0xffe4e4e7','TALLY=0xfff04444']:check(v in main,'palette value missing: '+v)
check('Theme.Material.Light' in (root/'res/values/styles.xml').read_text(),'light base theme')
# every icon control is labelled for TalkBack
for m in re.finditer(r'icon\("([a-z]+)","([^"]*)"',main):check(m.group(2).strip()!='','icon '+m.group(1)+' has no accessibility label')
# Custom is a disclosure only: it never writes a mix, tempo, scene or capture value
d=body(' View disclosure(')
for w in ['smartMix=','preset=','effectMix=','bpm=','beatsPerBar=','gain=','pan=','reverb=','sceneSlots=','sceneCuts=','save()']:check(w not in d,'disclosure writes '+w)
mix=body(' void mixSheet(){')
mode=mix[mix.index('for(String m:new String[]{"Auto Mix","Custom Mix"})'):mix.index('box.addView(mode);')]
check('smartMix' not in mode and 'applySmartMix' not in mode,'Auto/Custom Mix toggle must not change Smart Mix')
check('{"Natural","Room"}' in mix,'"Natural" maps to the existing Room preset id')
check(mix.count('smartMix=')==1 and 'smart.setOnCheckedChangeListener((b,on)->{smartMix=on;applySmartMix();' in mix,'Smart Mix changes only on its own switch')
check('Math.abs(t.pan)<.01?"Pan · Centre"' in main,'near-zero pan stays the automatic position')
# nothing removed: every former control is still reachable
for label in ['"Tap tempo"','"▶  Play click"','"One-bar count-in"','"Countdown"','"Previous takes"','"Headphones overall"','"Shared scene"','"Apply scene"','"Mirror · on (like a mirror)"','cameraLookRows(','"Full mix · WAV"','"All takes together · MP4"','"Watch all takes"','"Developer · original take audio · ZIP"','"Save diagnostics · TXT"','"Copy diagnostics"','"Share diagnostics"','"✓  Keep · next layer"','"↻  Retake"','"▶  Listen together"','"Versions"','"Rename"','"Timing"','"Delete take"','"Reset to automatic"','"S · Solo"','"Pan · Reverb"','"Last export · open"','tierRows(more);','"Name this layer"']:
    check(label in main,'control missing after redesign: '+label)
for tag in ['"review-close"','"review-mix"','"review-restart"','"review-toggle"']:check(tag in main,'QA review tag missing: '+tag)
# diagnostics stay at the top of the Export sheet
e=body(' void exportSheet(){')
check(e.index('diagnosticsRow(box)')<e.index('"All takes together · MP4"'),'diagnostics row first in Export')
# 0.11.0-design1 crashed at launch on API 34: Window.getInsetsController() dereferences a DecorView that does not exist
# before setContentView. The light bars must go through getDecorView() first and can never throw out of onCreate.
check('getWindow().getInsetsController()' not in main,'Window.getInsetsController() before setContentView crashes on API 34 (design1 launch crash)')
oc=body(' @Override public void onCreate(Bundle b){')
check('getDecorView().getWindowInsetsController()' in oc and 'catch(RuntimeException e){Diag.log("ui","system-bars"' in oc,'light system bars: decor first, guarded and logged')
# design2 emulator audit (D-03/D-04): setSingleLine() resets TextView.setMinHeight, setBackground() after setPadding()
# replaces the padding with the drawable's, and the stage had no label.
check('name.setSingleLine();name.setMinimumHeight(dp(48));' in main,'session name keeps a 48 dp View minimum after setSingleLine')
end=main.find('chipBar.addView(bpmPill');check(end>0,'BPM pill sits in the top strip with the takes (design8)');bp=main[main.index('bpmPill=text('):end if end>0 else len(main)]
check(bp.index('bpmPill.setBackground(')<bp.index('bpmPill.setPadding(') and 'bpmPill.setMinimumHeight(dp(48))' in bp,'BPM pill padding set after its background, 48 dp minimum')
check('stage=new FeatherStage(this);stage.setContentDescription(' in main,'stage has an accessibility label')
# design3 screenshots at 360 dp / 390 dp + font 1.3: history icon scrolled off, message drawn over the record button,
# two-line row buttons clipped by a fixed height.
check('chipBar.addView(versions,' in main and 'clips.addView(versions' not in main,'history icon pinned outside the scrolling take chips')
check('LinearLayout.LayoutParams ml=new LinearLayout.LayoutParams(-2,-2);' in main and 'dock.addView(message,ml);' in main,'stage message line wraps its height (large fonts)')
check('void rowButton(LinearLayout r,Button b){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);' in main,'row buttons wrap their label height')
# 0.11 bold colour (owner, 2026-12-10): primary controls are SOLID function colours in their normal state, with white
# or dark ink chosen by measured contrast; secondary controls neutral; key-like press; disabled/selected states; no gradients.
cols={'REC':'ff453a','PLAYC':'3478f6','MIXC':'8957e5','TEMPOC':'f9bf36','OKC':'20b981','FXC':'ec4899','SCENEC':'0891b2','SYNCC':'f97316','MICC':'ec4899'}
for k,v in cols.items():check(k+'=0xff'+v in main,'owner colour missing: '+k+' #'+v)
def lum(h):
    c=[int(h[i:i+2],16)/255 for i in (0,2,4)];c=[x/12.92 if x<=.03928 else ((x+.055)/1.055)**2.4 for x in c];return .2126*c[0]+.7152*c[1]+.0722*c[2]
def contrast(x,y):
    x,y=lum(x),lum(y);return (max(x,y)+.05)/(min(x,y)+.05)
# design8: foregrounds by measured contrast (Ink, measured per colour in tests/test_camera_stage.py): icons >= 3:1, labels >= 4.5:1
check('return solid(fill)?Ink.icon(fill):INK;' in main and 'return solid(fill)?Ink.text(fill):INK;' in main,'icon and label ink come from the measured contrast')
check(',ink=textOn(fill);' in body(' void tint(Button b,int color){'),'text buttons use the label ink')
check('b.captionInk=color==INK?INK:textOn(color);' in main and 'if(captionInk!=0){p.setColor(captionInk);' in (root/'src/com/jammi/studio/JamIcon.java').read_text(),'tool captions use the label ink, icons the icon ink')
check('tint(b,color);press(b);' in body(' Button button(String s,'),'every text button gets the press animation')
check('press(b);' in body(' Button icon(String glyph,'),'every icon key gets the press animation')
check(' GradientDrawable fillShape(' in main and '-android.R.attr.state_enabled' in body(' GradientDrawable fillShape(') and 'android.R.attr.state_selected' in body(' GradientDrawable fillShape('),'fills have disabled and selected states')
# solid in the NORMAL state (not only when selected)
for frag,what in [('record=icon("record","Record a take",BG,REC,','record key red'),('play=icon("play","Play all takes",PLAYC,0xffffffff,','stage play solid blue'),('icon("mix","Live mixer",MIXC,0xffffffff,','stage mixer solid purple'),
                  ('"Tempo",TEMPOC,this::metronomeSheet','Tempo tool solid amber'),('icon("minus","Slower",TEMPOC,INK,','tempo minus solid amber'),('icon("plus","Faster",TEMPOC,INK,','tempo plus solid amber'),
                  ('button("Tap tempo",TEMPOC,','Tap tempo solid amber'),('"▶  Play click",TEMPOC,null)','Play click solid amber'),('"✓  Keep · next layer",OKC,','Keep solid green'),('"Apply scene",OKC,','Apply scene solid green'),
                  ('"▶  Listen together",()->{sheet.dismiss();reviewSession();}),PLAYC)','Listen together solid blue'),('"Play mix",PLAYC,0xffffffff,','mixer play bar solid blue'),('button("❚❚  Pause",PLAYC,','Preview pause solid blue'),
                  ('button("Mix",MIXC,this::mixSheet)','Preview Mix solid purple'),('preset.equals(p[1])?FXC:BG','selected sound solid pink'),('shape(REC,20)','New jam solid red')]:
    check(frag in main,'not solid: '+what)
for pale in ['_SOFT','TEMPO_FILL']:check(pale not in main,'pale pastel fill still used: '+pale)
for frag,what in [('"Scene layout","Scene",SCENEC,','Scene tool solid turquoise'),('syncCaption(),SYNCC,this::syncSheet','Sync tool solid orange'),('"Phone",MICC,this::microphoneSheet','Mic tool solid pink')]:check(frag in main,'not solid: '+what)
# design8 camera-first stage (owner brief, 2026-12-11): the largest complete 9:16 frame, full width when the height allows;
# header, take strip and transport on its edges; no side padding on the record page; bars follow the dark page
check('placeStage(View.MeasureSpec.getSize(ws),View.MeasureSpec.getSize(hs),stageWrap,chipBar);' in main and 'int[] f=StageFrame.place(w,h,head);' in main,'stage sized by StageFrame (full-width 9:16)')
check('root.addView(stageWrap,new LinearLayout.LayoutParams(-1,0,1))' not in main,'no stretched letterboxing container for the stage')
check('final int side=cam?0:dp(18);' in main and 'v.setPadding(cam?bars.left:side,' in main,'record page: no side padding, system insets only')
check(all(x in main for x in ['area.addView(header,','area.addView(chipBar,','area.addView(dock,','dock.addView(transport);','dock.addView(footer);']),'header, take strip and transport overlay the stage edges')
check('int z=v==record?72:56;' in main,'record key 72 dp, play and mixer 56 dp')
check('systemBars(!cam);' in main and body(' void systemBars(boolean light){').count('catch(RuntimeException e){Diag.log("ui","system-bars"')==1,'light bar icons over the camera page, guarded')
check('Diag.log("ui","stage-frame",' in main,'real phone stage geometry is logged for the diagnostics')
jam=(root/'src/com/jammi/studio/JamIcon.java').read_text()
check('p.setColor(ink);p.setAlpha(a);c.drawCircle(cx,cy,r,p);' in jam,'record key is a solid disc')
for g in ['LinearGradient','RadialGradient','setColors(','setGradientType(']:check(g not in main and g not in jam,'no gradients: '+g)
# QA harness (design7 runs): Preview closes the camera on the main thread (~5.4 s on the emulator), so the design mode must wait
# until the stage window has its focus back from the last sheet, or the pending FocusEvent turns into an input ANR that kills the run
wf=(root/'qa/android/Workflow.java').read_text();dz=wf[wf.index('    void design() throws Exception {'):wf.index('    void phase1()')]
check('a.hasWindowFocus()' in dz and dz.index('a.hasWindowFocus()')<dz.index('a.reviewSession()'),'design mode waits for window focus before opening Preview')
check('mainStack()' in wf and 'UI-STALL' in wf,'harness logs the main-thread stack when a UI action stalls')
# design8b: while recording the keys over the camera are disabled; they turn dark glass with dim white ink, never the light grey of the light pages
scr=main[main.index(' void screen(){'):main.index(' LinearLayout openSheet(')]
check('camKeys?GLASS:DISABLED_FILL' in main and 'if(camKeys)b.offInk=0x99ffffff;' in main,'camera-stage keys get a dark disabled fill and a white disabled ink')
check('camKeys=cam;' in scr and scr.rstrip().endswith('}camKeys=false;lock();\n }') and main.count('camKeys=')==2,'camera key style is on only while screen() builds the camera page')
check(jam.count('if(!isEnabled()&&offInk!=0)p.setColor(offInk);')==2,'JamIcon draws icon and caption with the disabled ink')
check('"D-08-camera-disabled-keys"' in dz and 'a.editControls' in dz,'QA measures the disabled key fills over the camera')
build=(root/'build.sh').read_text()
for t in sorted((root/'tests').glob('test_*.py')):check(('python3 tests/%s "$ECJ_JAR"'%t.name) in build,'the signed build runs '+t.name)
if fails:
    print('\n'.join('FAIL: '+f for f in fails));sys.exit(1)
print('PASS: minimal UI guards (palette, labels, Custom is disclosure-only, Natural=Room, every control kept, QA tags)')
