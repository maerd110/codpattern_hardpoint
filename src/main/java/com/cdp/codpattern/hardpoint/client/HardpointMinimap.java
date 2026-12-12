package com.cdp.codpattern.hardpoint.client;

import com.cdp.codpattern.client.ClientMatchState;
import com.cdp.codpattern.client.gui.minimap.MinimapClient;
import com.cdp.codpattern.client.gui.minimap.MinimapData;
import com.cdp.codpattern.hardpoint.HardpointAddon;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;

@Mod.EventBusSubscriber(modid = HardpointAddon.MOD_ID, value = Dist.CLIENT)
public final class HardpointMinimap {
    private static final ResourceLocation SOURCE = ResourceLocation.fromNamespaceAndPath(HardpointAddon.MOD_ID, "hills");
    private static MinimapClient.Session session;
    private static HardpointView applied;

    private HardpointMinimap() {}

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        var view = HardpointView.read();
        var current = view != null && "PLAYING".equals(ClientMatchState.currentPhase())
                ? MinimapClient.currentSession().orElse(null) : null;
        if (current == session && view == applied) return;
        var arena = current == null ? null : arena(view, current.room(), current.dimension());
        if (session != null && (session != current || arena == null)) {
            MinimapClient.clearLayer(SOURCE, session);
            MinimapClient.hide(SOURCE, session);
            session = null;
            applied = null;
        }
        if (arena == null) return;
        MinimapClient.show(SOURCE, current, arena);
        MinimapClient.submit(SOURCE, current, objectives(view));
        session = current;
        applied = view;
    }

    static MinimapData.Arena arena(HardpointView view, String room, ResourceLocation dimension) {
        if (!"PLAYING".equals(view.state.phaseKey()) || !room.equals(view.state.roomKey())
                || !dimension.toString().equals(view.value("mapDimension", ""))) return null;
        int minX = view.number("minimapMinX", Integer.MAX_VALUE);
        int minZ = view.number("minimapMinZ", Integer.MAX_VALUE);
        int maxX = view.number("minimapMaxX", Integer.MIN_VALUE);
        int maxZ = view.number("minimapMaxZ", Integer.MIN_VALUE);
        return minX < maxX && minZ < maxZ ? new MinimapData.Arena(minX, minZ, maxX, maxZ) : null;
    }

    static MinimapData.Layer objectives(HardpointView view) {
        // The server only includes "next" for the opening and the preview window.
        var markers = new ArrayList<MinimapData.Marker>(2);
        if (view.current != null) markers.add(marker(view.current, view.statusColor(), false));
        if (view.next != null) markers.add(marker(view.next, HardpointView.LILAC, true));
        return new MinimapData.Layer(false, markers, null);
    }

    private static MinimapData.Marker marker(HardpointView.Hill hill, int color, boolean preview) {
        var center = hill.bounds().getCenter();
        var style = new MinimapData.Style(color, preview ? .85f : 1f, preview ? -1 : 0, false, false);
        return new MinimapData.Marker(MinimapData.OBJECTIVE, center.x, center.z, 0,
                Component.literal("P" + hill.index()), style);
    }
}
