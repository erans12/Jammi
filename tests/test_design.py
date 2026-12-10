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
bp=main[main.index('bpmPill=text('):main.index('stageWrap.addView(bpmPill')]
check(bp.index('bpmPill.setBackground(')<bp.index('bpmPill.setPadding(') and 'bpmPill.setMinimumHeight(dp(48))' in bp,'BPM pill padding set after its background, 48 dp minimum')
check('stage=new FeatherStage(this);stage.setContentDescription(' in main,'stage has an accessibility label')
# design3 screenshots at 360 dp / 390 dp + font 1.3: history icon scrolled off, message drawn over the record button,
# two-line row buttons clipped by a fixed height.
check('chipBar.addView(versions,' in main and 'clips.addView(versions' not in main,'history icon pinned outside the scrolling take chips')
check('root.addView(message,new LinearLayout.LayoutParams(-1,-2));' in main,'stage message line wraps its height (large fonts)')
check('void rowButton(LinearLayout r,Button b){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);' in main,'row buttons wrap their label height')
# 0.11 visual polish on design4 (owner, 2026-12-10): one colour family per function, secondary controls neutral,
# key-like press, clear disabled/selected states, no gradients; layout untouched.
for v in ['REC=0xffe0503c','PLAYC=0xff2f6cc9','MIXC=0xff6b54c9','TEMPOC=0xff9a5b00','OKC=0xff1b8159','FXC=0xffbf3f78']:check(v in main,'function colour missing: '+v)
check('tint(b,color);press(b);' in body(' Button button(String s,'),'every text button gets the press animation')
check('press(b);' in body(' Button icon(String glyph,'),'every icon key gets the press animation')
check(' GradientDrawable fillShape(' in main and '-android.R.attr.state_enabled' in body(' GradientDrawable fillShape(') and 'android.R.attr.state_selected' in body(' GradientDrawable fillShape('),'fills have disabled and selected states')
check('record=icon("record","Record a take",BG,REC,' in main,'record key in coral')
check('play=icon("play","Play all takes",PLAY_SOFT,PLAYC,' in main and 'icon("mix","Live mixer",MIX_SOFT,MIXC,' in main,'playback blue, mixer lavender')
check('"✓  Keep · next layer",OKC,' in main and '"Apply scene",OKC,' in main,'keep / confirm in mint')
check('countIn==seconds?TEMPO_FILL:BG' in main and 'if(fill==TEMPO_FILL)return TEMPO_DEEP;' in main,'selected tempo chips in warm amber with dark text')
check('"Tempo",TEMPOC,this::metronomeSheet' in main and 'preset.equals(p[1])?FXC:BG' in main,'tempo amber, effects pink')
check('"Scene layout","Scene",INK,' in main,'secondary tools stay neutral')
for g in ['LinearGradient','RadialGradient','setColors(','setGradientType(']:check(g not in main,'no gradients: '+g)
if fails:
    print('\n'.join('FAIL: '+f for f in fails));sys.exit(1)
print('PASS: minimal UI guards (palette, labels, Custom is disclosure-only, Natural=Room, every control kept, QA tags)')
