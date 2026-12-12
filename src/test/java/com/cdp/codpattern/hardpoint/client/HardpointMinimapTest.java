package com.cdp.codpattern.hardpoint.client;

import com.cdp.codpattern.app.match.model.ModePlayerValue;
import com.cdp.codpattern.app.match.model.ModeRuntimeStateSnapshot;
import com.cdp.codpattern.client.gui.minimap.MinimapData;
import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class HardpointMinimapTest {
    private static final String ROOM = "hardpoint|arena";
    private static final ResourceLocation WORLD = ResourceLocation.fromNamespaceAndPath("minecraft", "overworld");

    public static void main(String[] args) {
        var fields = new HashMap<String, ModePlayerValue>();
        fields.put("mapDimension", ModePlayerValue.ofString(WORLD.toString()));
        fields.put("minimapMinX", ModePlayerValue.ofInt(-14));
        fields.put("minimapMinZ", ModePlayerValue.ofInt(-12));
        fields.put("minimapMaxX", ModePlayerValue.ofInt(35));
        var incomplete = view("PLAYING", fields);
        require(HardpointMinimap.arena(incomplete, ROOM, WORLD) == null, "Missing edge must disable the map");
        fields.put("minimapMaxZ", ModePlayerValue.ofInt(-12));
        require(HardpointMinimap.arena(view("PLAYING", fields), ROOM, WORLD) == null, "Zero depth arena");
        fields.put("minimapMaxZ", ModePlayerValue.ofInt(23));
        for (String phase : List.of("WAITING", "COUNTDOWN", "WARMUP", "ENDED")) {
            require(HardpointMinimap.arena(view(phase, fields), ROOM, WORLD) == null, "Map visible in " + phase);
        }
        hill(fields, "next", 1, -5);
        var opening = view("PLAYING", fields);
        require(new MinimapData.Arena(-14, -12, 35, 23).equals(HardpointMinimap.arena(opening, ROOM, WORLD)),
                "The arena maximum is already exclusive");
        require(HardpointMinimap.arena(opening, "hardpoint|other", WORLD) == null, "Wrong room");
        require(HardpointMinimap.arena(opening, ROOM, ResourceLocation.fromNamespaceAndPath("test", "other")) == null,
                "Wrong dimension");
        var first = HardpointMinimap.objectives(opening).markers();
        require(first.size() == 1 && first.get(0).x() == -3.5 && first.get(0).z() == 4.5
                && first.get(0).label().getString().equals("P1"), "Opening preview and block center");

        fields.keySet().removeIf(k -> k.startsWith("next"));
        hill(fields, "point", 1, -5);
        fields.put("status", ModePlayerValue.ofString("RED"));
        var held = HardpointMinimap.objectives(view("PLAYING", fields));
        require(held.markers().size() == 1 && held.markers().get(0).style().color() == HardpointView.RED
                && !held.jammed() && held.scan() == null, "Only the active hill until preview");
        fields.put("status", ModePlayerValue.ofString("CONTESTED"));
        hill(fields, "next", 2, 8);
        var preview = HardpointMinimap.objectives(view("PLAYING", fields)).markers();
        require(preview.size() == 2 && preview.get(0).style().color() == HardpointView.AMBER
                && preview.get(1).style().color() == HardpointView.LILAC
                && preview.get(1).label().getString().equals("P2")
                && preview.stream().allMatch(marker -> marker.type().equals(MinimapData.OBJECTIVE)), "Rotation preview");
        System.out.println("Hardpoint minimap bounds and objectives passed");
    }

    private static HardpointView view(String phase, Map<String, ModePlayerValue> fields) {
        return new HardpointView(new ModeRuntimeStateSnapshot(ROOM, phase, 120, List.of(), fields, List.of(), 1), 0);
    }

    private static void hill(Map<String, ModePlayerValue> fields, String prefix, int index, int x) {
        fields.put(prefix + "Index", ModePlayerValue.ofInt(index));
        fields.put(prefix + "MinX", ModePlayerValue.ofInt(x));
        fields.put(prefix + "MaxX", ModePlayerValue.ofInt(x + 2));
        for (String edge : List.of("Min", "Max")) {
            fields.put(prefix + edge + "Z", ModePlayerValue.ofInt(4));
            fields.put(prefix + edge + "Y", ModePlayerValue.ofInt(64));
        }
    }

    private static void require(boolean pass, String message) {
        if (!pass) throw new AssertionError(message);
    }
}
