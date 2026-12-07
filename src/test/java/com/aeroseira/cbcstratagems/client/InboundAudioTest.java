package com.aeroseira.cbcstratagems.client;

import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

@net.neoforged.neoforge.gametest.GameTestHolder("minecraft")
@net.neoforged.neoforge.gametest.PrefixGameTestTemplate(false)
public class InboundAudioTest {
    @net.minecraft.gametest.framework.GameTest(template = "bastion/mobs/empty")
    public static void inboundCueRemoval(net.minecraft.gametest.framework.GameTestHelper test) {
        var marker = new com.aeroseira.cbcstratagems.entity.StratagemMarkerEntity(
                com.aeroseira.cbcstratagems.registry.ModEntityTypes.STRATAGEM_MARKER.get(), test.getLevel());
        var id = marker.getId();
        var state = marker.saveWithoutId(new net.minecraft.nbt.CompoundTag());
        state.putInt("remaining_ticks", 8);
        marker.load(state);
        var abort = new StratagemNotificationAudio.CueOwners(Set.of(id));
        test.assertTrue(abort.aborted(Map.of(id, marker.remainingTicks()), Map.of()), "early removal fades");
        marker.handleEntityEvent((byte)64);
        var arrival = new StratagemNotificationAudio.CueOwners(Set.of(id));
        test.assertTrue(!arrival.aborted(Map.of(id, marker.remainingTicks()), Map.of()), "arrival event preserves tail");
        test.succeed();
    }

    @Test void finalVoiceKeepsItsTailAtZeroOrRemovalOnTheLastTick() {
        var cue = new StratagemNotificationAudio.CueOwners(Set.of(3));
        assertFalse(cue.aborted(Map.of(3, 2), Map.of(3, 1)));
        assertFalse(cue.aborted(Map.of(3, 1), Map.of(3, 0)));
        assertFalse(cue.aborted(Map.of(3, 0), Map.of()));
        cue = new StratagemNotificationAudio.CueOwners(Set.of(3));
        assertFalse(cue.aborted(Map.of(3, 3), Map.of()));
    }

    @Test void zeroClockAndArrivalLabelEachOwnTenTicks() {
        for (int tick = 1; tick <= 20; tick++) {
            var text = (net.minecraft.network.chat.contents.TranslatableContents)
                    StratagemMarkerOverlay.countdownText(0, tick, 0).getContents();
            assertEquals("overlay.cbc_stratagems.marker." + (tick <= 10 ? "countdown" : "impact"), text.getKey());
            if (tick <= 10) assertArrayEquals(new Object[]{"00:00"}, text.getArgs());
        }
    }

    @Test void fadesOnlyIfEveryOwnerAbortsBeforeArrival() {
        var cue = new StratagemNotificationAudio.CueOwners(Set.of(3, 4));
        assertFalse(cue.aborted(Map.of(3, 9, 4, 10), Map.of(4, 9)));
        assertTrue(cue.aborted(Map.of(4, 9), Map.of()));
        cue = new StratagemNotificationAudio.CueOwners(Set.of(3, 4));
        assertFalse(cue.aborted(Map.of(3, 1, 4, 10), Map.of(4, 9)));
        assertFalse(cue.aborted(Map.of(4, 9), Map.of()));
    }
}
