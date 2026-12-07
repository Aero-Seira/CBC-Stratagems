package com.aeroseira.cbcstratagems.client;

import com.aeroseira.cbcstratagems.client.StratagemNotificationAudio.CueSpec;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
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
        var lastTicks = new HashMap<>(Map.of(id, marker.remainingTicks()));
        marker.handleEntityEvent((byte)64);
        var finalCue = CueSpec.removedCue(lastTicks, id, marker.remainingTicks()).orElseThrow();
        test.assertTrue(finalCue.equals(new CueSpec("stratagem_inbound_1", 1f)), "zero on departure plays the arrival");
        test.assertTrue(CueSpec.removedCue(lastTicks, id, marker.remainingTicks()).isEmpty(),
                "arrival is consumed exactly once");
        test.assertTrue(!finalCue.owners(Set.of(id)).aborted(Map.of(), Map.of()), "removed owner preserves full arrival tail");
        var arrival = new StratagemNotificationAudio.CueOwners(Set.of(id));
        test.assertTrue(!arrival.aborted(Map.of(id, marker.remainingTicks()), Map.of()), "arrival event preserves tail");
        test.succeed();
    }

    @Test void inboundCuesFollowHudBoundariesAndStaySilentDuringTheHold() {
        var played = new ArrayList<Map.Entry<Integer, CueSpec>>();
        Integer previous = null;
        for (int tick = 80; tick >= 0; tick--) {
            var cue = CueSpec.inboundCue(previous, tick);
            if (cue.isPresent()) played.add(Map.entry(tick, cue.get()));
            previous = tick;
        }
        assertEquals(List.of(
                Map.entry(60, new CueSpec("stratagem_inbound_3", 1f)),
                Map.entry(40, new CueSpec("stratagem_inbound_2", 1f)),
                Map.entry(20, new CueSpec("stratagem_inbound_2", 1.12f)),
                Map.entry(0, new CueSpec("stratagem_inbound_1", 1f))), played);
        assertTrue(CueSpec.inboundCue(0, 0).isEmpty());
        assertTrue(CueSpec.inboundCue(null, 0).isEmpty());
    }

    @Test void shortCountdownPlaysThePitchedTickThenArrives() {
        assertEquals(new CueSpec("stratagem_inbound_2", 1.12f), CueSpec.inboundCue(null, 20).orElseThrow());
        assertTrue(CueSpec.inboundCue(20, 1).isEmpty());
        assertEquals(new CueSpec("stratagem_inbound_1", 1f), CueSpec.inboundCue(1, 0).orElseThrow());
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
