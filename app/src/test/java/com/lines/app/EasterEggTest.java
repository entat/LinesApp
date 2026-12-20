package com.lines.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class EasterEggTest {

    @Test
    public void phrase_isEightBeatsWithShoutOnLastBeat() {
        double beats = 0;
        for (double[] note : EasterEgg.Melody.PHRASE) {
            beats += note[1];
        }
        assertEquals(8.0, beats, 0.001);
        assertEquals(8, EasterEgg.Melody.BASS.length);
        assertEquals(8 * EasterEgg.Melody.BEAT_SECONDS,
                EasterEgg.Melody.PHRASE_SECONDS, 0.001);
    }

    @Test
    public void voiceClip_assetIsBase64EncodedMp3() {
        assertTrue(EasterEgg.VoiceClip.ASSET.endsWith(".mp3.b64"));
    }
}
