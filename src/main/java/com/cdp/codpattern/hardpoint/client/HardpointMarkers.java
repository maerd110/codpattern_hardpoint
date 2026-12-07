package com.cdp.codpattern.hardpoint.client;

import com.cdp.codpattern.client.gui.GuiTextHelper;
import com.cdp.codpattern.hardpoint.HardpointAddon;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL11;

import static com.cdp.codpattern.hardpoint.client.HardpointView.*;

@Mod.EventBusSubscriber(modid = HardpointAddon.MOD_ID, value = Dist.CLIENT)
public final class HardpointMarkers {
    private static final int HALF_SIZE = 16;
    private static final float SCREEN_HEIGHT = .055f;
    private static final MultiBufferSource.BufferSource MARKERS = MultiBufferSource.immediate(new BufferBuilder(1536));
    private static final float STRIPE = .12f;
    private static final RenderType FLOOR = RenderType.create("codpattern_hardpoint_floor",
            DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS, 256, false, false,
            RenderType.CompositeState.builder()
                    .setShaderState(new RenderStateShard.ShaderStateShard(GameRenderer::getPositionColorShader))
                    .createCompositeState(false));

    // Screen coordinates lay out the two signs. The matrix keeps each sign at its own scene depth.
    private record Projection(Hill hill, Matrix4f matrix, float x, float y) {}

    private HardpointMarkers() {}

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        boolean floorStage = event.getStage() == RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS;
        if (!floorStage && event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.screen != null || mc.options.hideGui
                || !event.getCamera().isInitialized()) return;
        var view = HardpointView.read();
        if (view == null || !mc.level.dimension().location().toString().equals(view.value("mapDimension", ""))) return;
        if (!"PLAYING".equals(view.state.phaseKey())) return;
        Hill active = view.current;
        if (floorStage && active != null) floor(event, active.bounds(), view.statusColor());
        if (mc.getOverlay() != null) return;
        int width = mc.getWindow().getWidth(), height = mc.getWindow().getHeight();
        float side = height * SCREEN_HEIGHT;
        var current = active == null || active.bounds().contains(mc.player.position())
                ? null : project(event, active, width, height);
        var next = view.next == null ? null : project(event, view.next, width, height);
        if (current == null && next == null) return;

        float fogStart = RenderSystem.getShaderFogStart();
        FogRenderer.setupNoFog();
        try {
            // Only show the compact signs on nearer terrain. Players are drawn after this pass.
            if (floorStage) {
                RenderSystem.enableDepthTest();
                RenderSystem.depthFunc(GL11.GL_GREATER);
            }
            float currentX = 0, currentY = 0;
            if (current != null) {
                currentX = inset(current.x(), width, side);
                currentY = inset(current.y(), height, side);
                String key = switch (view.status) {
                    case "RED" -> "marker_red";
                    case "BLUE" -> "marker_blue";
                    case "CONTESTED" -> "marker_contested";
                    default -> "marker_capture";
                };
                badge(current, currentX, currentY, width, height, tr(key), view.statusColor(), false, true, floorStage);
            }
            if (next != null) {
                float x = inset(next.x(), width, side), y = inset(next.y(), height, side);
                boolean overlap = current != null && Math.abs(currentX - x) < side * 1.1f
                        && Math.abs(currentY - y) < side * 1.25f;
                if (overlap) {
                    float step = side * 1.15f;
                    x = currentX + (currentX + step + side * .5f < width ? step : -step);
                }
                badge(next, x, y, width, height, tr(active == null ? "marker_opening" : "marker_next"),
                        LILAC, true, !overlap, floorStage);
            }
            MARKERS.endBatch();
        } finally {
            if (floorStage) RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.setShaderFogStart(fogStart);
        }
    }

    private static Projection project(RenderLevelStageEvent event, Hill hill, int width, int height) {
        var bounds = hill.bounds();
        var centre = bounds.getCenter();
        var delta = new Vec3(centre.x, Math.min(bounds.minY + 2.6, bounds.maxY + .45), centre.z)
                .subtract(event.getCamera().getPosition());
        if (delta.lengthSqr() < .49) return null;
        var look = event.getCamera().getLookVector();
        double depth = delta.x * look.x() + delta.y * look.y() + delta.z * look.z();
        float focalScale = Math.abs(event.getProjectionMatrix().m11());
        if (depth <= .05 || focalScale == 0) return null;

        var mc = Minecraft.getInstance();
        // Only pull points inside the far clip plane. Foreground players and walls retain their true depth.
        double projection = Math.min(1, mc.gameRenderer.getDepthFar() * .99 / depth);
        float scale = (float)(depth * projection * SCREEN_HEIGHT / (HALF_SIZE * focalScale));
        var matrix = new Matrix4f(event.getPoseStack().last().pose())
                .translate((float)(delta.x * projection), (float)(delta.y * projection), (float)(delta.z * projection))
                .rotate(mc.getEntityRenderDispatcher().cameraOrientation())
                .scale(-scale, -scale, scale);
        var clip = new Vector4f(matrix.m30(), matrix.m31(), matrix.m32(), 1).mul(event.getProjectionMatrix());
        if (clip.w <= 0 || Math.abs(clip.x) > clip.w || Math.abs(clip.y) > clip.w) return null;
        return new Projection(hill, matrix, (1 + clip.x / clip.w) * width / 2, (1 - clip.y / clip.w) * height / 2);
    }

    private static float inset(float pixel, int extent, float side) {
        return Mth.clamp(pixel, side / 2 + 1, extent - side / 2 - 1);
    }

    private static void badge(Projection p, float x, float y, int width, int height, String state,
                              int color, boolean next, boolean showName, boolean behindTerrain) {
        float pixelsPerUnit = height * SCREEN_HEIGHT / (2 * HALF_SIZE);
        var matrix = new Matrix4f(p.matrix()).translate((x - p.x()) / pixelsPerUnit, (y - p.y()) / pixelsPerUnit, 0);
        double screenRadius = Math.hypot(x - width * .5, y - height * .5) * 2 / height;
        float opacity = (float) Mth.clampedMap(screenRadius, .05, .20, .25, 1);
        String title = "P" + p.hill().index();
        if (behindTerrain) {
            wallHint(matrix, title, color, opacity, next);
            return;
        }
        var plate = RenderType.textBackground();
        var quad = MARKERS.getBuffer(plate);
        int accent = fade(color, opacity);
        int outline = fade(color, opacity * .81f);
        int fill = fade(next ? 0x70292134 : 0x70221D2B, opacity);
        // Tile the translucent plate and border so quad sorting cannot tint one edge twice.
        rect(quad, matrix, -15, -15, 15, 15, fill);
        for (int row = -16; row <= 15; row += 31) {
            if (next) {
                rect(quad, matrix, -16, row, -8, row + 1, outline);
                rect(quad, matrix, -8, row, 8, row + 1, fill);
                rect(quad, matrix, 8, row, 16, row + 1, outline);
            } else rect(quad, matrix, -16, row, 16, row + 1, outline);
        }
        for (int col = -16; col <= 15; col += 31) {
            if (next) {
                rect(quad, matrix, col, -15, col + 1, -8, outline);
                rect(quad, matrix, col, -8, col + 1, 8, fill);
                rect(quad, matrix, col, 8, col + 1, 15, outline);
            } else rect(quad, matrix, col, -15, col + 1, 15, outline);
        }
        String name = p.hill().name();
        boolean named = showName && Math.abs(p.x() - width * .5f) < width * .19f
                && Math.abs(p.y() - height * .5f) < height * .225f && !name.isBlank() && !name.equalsIgnoreCase(title);
        if (named) {
            var font = Minecraft.getInstance().font;
            name = GuiTextHelper.ellipsize(font, name, 74);
            int half = (font.width(name) + 1) / 2 + 3;
            rect(quad, matrix, -half, 18, half, 30, fade(0x70201B28, opacity));
        }
        MARKERS.endBatch(plate);
        int ink = fade(INK, opacity);
        text(matrix, title, -13, 1.9f, ink, 28);
        text(matrix, state, 2, 1.6f, accent, 29);
        if (named) text(matrix, name, 20, 1f, ink, 74);
    }

    private static void wallHint(Matrix4f matrix, String title, int color, float opacity, boolean next) {
        var font = Minecraft.getInstance().font;
        int width = font.width(title);
        float scale = Math.min(1.5f, 28f / width);
        float half = width * scale / 2 + 2;
        var plate = RenderType.textBackgroundSeeThrough();
        var quad = MARKERS.getBuffer(plate);
        rect(quad, matrix, -half, -8, half, 6, fade(0x78221D2B, opacity));
        int accent = fade(color, opacity * .8f);
        if (next) {
            rect(quad, matrix, -half, 6, -half / 2, 7, accent);
            rect(quad, matrix, half / 2, 6, half, 7, accent);
        } else {
            rect(quad, matrix, -half, 6, half, 7, accent);
        }
        MARKERS.endBatch(plate);
        var transform = new Matrix4f(matrix).translate(0, -5.5f, 0).scale(scale);
        font.drawInBatch(title, -width / 2f, 0, fade(INK, opacity * .9f), false, transform, MARKERS,
                Font.DisplayMode.SEE_THROUGH, 0, LightTexture.FULL_BRIGHT);
    }

    private static int fade(int color, float opacity) {
        return Math.round((color >>> 24) * opacity) << 24 | (color & 0xFFFFFF);
    }

    private static void rect(VertexConsumer quad, Matrix4f matrix, float left, float top, float right, float bottom,
                             int color) {
        quad.vertex(matrix, left, top, 0).color(color).uv2(LightTexture.FULL_BRIGHT).endVertex();
        quad.vertex(matrix, left, bottom, 0).color(color).uv2(LightTexture.FULL_BRIGHT).endVertex();
        quad.vertex(matrix, right, bottom, 0).color(color).uv2(LightTexture.FULL_BRIGHT).endVertex();
        quad.vertex(matrix, right, top, 0).color(color).uv2(LightTexture.FULL_BRIGHT).endVertex();
    }

    private static void text(Matrix4f matrix, String value, int top, float scale, int color, int maxWidth) {
        var font = Minecraft.getInstance().font;
        int width = font.width(value);
        if (width == 0) return;
        float fit = Math.min(scale, (float)maxWidth / width);
        var transform = new Matrix4f(matrix).translate(0, top, 0).scale(fit);
        font.drawInBatch(value, -width / 2f, 0, color, false, transform, MARKERS,
                Font.DisplayMode.POLYGON_OFFSET, 0, LightTexture.FULL_BRIGHT);
    }

    /** An upward-facing footprint uses terrain depth, so walls and floors occlude the strips. */
    private static void floor(RenderLevelStageEvent event, AABB box, int color) {
        var mc = Minecraft.getInstance();
        var floorBlock = BlockPos.containing(box.getCenter().x, box.minY, box.getCenter().z);
        double floorY = box.minY;
        if (mc.level.hasChunkAt(floorBlock)) {
            var shape = mc.level.getBlockState(floorBlock).getCollisionShape(mc.level, floorBlock);
            if (!shape.isEmpty()) floorY += shape.max(Direction.Axis.Y);
        }
        var camera = event.getCamera().getPosition();
        var matrix = new Matrix4f(event.getPoseStack().last().pose())
                .translate((float)(box.minX - camera.x), (float)(floorY + .012 - camera.y), (float)(box.minZ - camera.z));
        var buffers = mc.renderBuffers().bufferSource();
        var out = buffers.getBuffer(FLOOR);
        float x = (float)box.getXsize(), z = (float)box.getZsize();
        strip(out, matrix, 0, 0, x, STRIPE, color);
        strip(out, matrix, 0, z - STRIPE, x, z, color);
        strip(out, matrix, 0, STRIPE, STRIPE, z - STRIPE, color);
        strip(out, matrix, x - STRIPE, STRIPE, x, z - STRIPE, color);
        buffers.endBatch(FLOOR);
    }
    private static void strip(VertexConsumer out, Matrix4f pose, float x0, float z0, float x1, float z1, int color) {
        out.vertex(pose, x0, 0, z0).color(color).endVertex();
        out.vertex(pose, x0, 0, z1).color(color).endVertex();
        out.vertex(pose, x1, 0, z1).color(color).endVertex();
        out.vertex(pose, x1, 0, z0).color(color).endVertex();
    }
}

