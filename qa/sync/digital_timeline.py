# Precision sync investigation, phase 3 (2026-12-17): digital timeline verification at the PCM level.
# Since 0.11.0-sync1 this harness is the build test tests/test_sync_digital.py (it reads the playback loop's own expressions from
# MainActivity instead of copying them, and also checks the stage's beat counter). This wrapper keeps the investigation's command working.
# Usage: python3 qa/sync/digital_timeline.py <ecj.jar>
import runpy,sys
from pathlib import Path
sys.argv=[str(Path(__file__).resolve().parents[2]/'tests/test_sync_digital.py')]+sys.argv[1:]
runpy.run_path(sys.argv[0],run_name='__main__')
