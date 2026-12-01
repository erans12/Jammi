package com.jammi.studio;
/** Maps camera elapsed-realtime microseconds to the audio monotonic nanosecond clock. */
final class VideoTimeline {
 static long monotonicNs(long cameraUs,long nanoNow,long elapsedNow){return cameraUs*1000+(nanoNow-elapsedNow);}
 static long leadMs(long audioZero,long firstVideoNs,long trimFrames){return Math.round((audioZero-firstVideoNs)/1000000.0+trimFrames*1000.0/48000);}
}
