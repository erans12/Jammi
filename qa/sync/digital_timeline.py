# Precision sync investigation, phase 3: digital timeline verification at the PCM level.
# Turned into the build gate tests/test_sync_digital.py with the D2 fix (Review resume/seek click origin). This wrapper keeps
# the investigation's command working: python3 qa/sync/digital_timeline.py <ecj.jar>
import runpy,sys
from pathlib import Path
runpy.run_path(str(Path(__file__).resolve().parents[2]/'tests'/'test_sync_digital.py'),run_name='__main__')
