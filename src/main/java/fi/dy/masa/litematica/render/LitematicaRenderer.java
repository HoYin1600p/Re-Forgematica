package fi.dy.masa.litematica.render;

import com.mojang.blaze3d.systems.RenderSystem;
import fi.dy.masa.litematica.config.Configs;
import fi.dy.masa.litematica.config.Hotkeys;
import fi.dy.masa.litematica.render.schematic.WorldRendererSchematic;
import fi.dy.masa.litematica.world.WorldSchematic;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.Framebuffer;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.Frustum;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.Matrix4f;

import javax.annotation.Nullable;

public class LitematicaRenderer
{
    private static final LitematicaRenderer INSTANCE = new LitematicaRenderer();
    private static final long SINGLE_THREADED_FRAME_CAP_NS = 50_000_000L;

    private MinecraftClient mc;
    private WorldRendererSchematic worldRenderer;
    private Frustum frustum;
    private int frameCount;
    private long finishTimeNano;

    private boolean renderCollidingSchematicBlocks;
    private boolean renderPiecewiseSchematic;
    private boolean renderPiecewiseBlocks;

    private LitematicaRenderer()
    {
    }

    public static LitematicaRenderer getInstance()
    {
        return INSTANCE;
    }

    public WorldRendererSchematic getWorldRenderer()
    {
        if (this.worldRenderer == null)
        {
            this.mc = MinecraftClient.getInstance();
            this.worldRenderer = new WorldRendererSchematic(this.mc);
        }

        return this.worldRenderer;
    }

    public void loadRenderers()
    {
        this.getWorldRenderer().loadRenderers();
    }

    public void onSchematicWorldChanged(@Nullable WorldSchematic worldClient)
    {
        this.getWorldRenderer().setWorldAndLoadRenderers(worldClient);
    }

    private void calculateFinishTime()
    {
        // TODO 1.15+
        long fpsTarget = 60L;

        if (Configs.Generic.RENDER_THREAD_NO_TIMEOUT.getBooleanValue())
        {
            this.finishTimeNano = System.nanoTime() + SINGLE_THREADED_FRAME_CAP_NS;
        }
        else
        {
            this.finishTimeNano = System.nanoTime() + Math.max(1000000000L / fpsTarget / 2L, 0L);
        }
    }

    public void renderSchematicOverlay(MatrixStack matrices, Matrix4f projMatrix)
    {
        boolean invert = Hotkeys.INVERT_OVERLAY_RENDER_STATE.getKeybind().isKeybindHeld();

        if (Configs.Visuals.ENABLE_SCHEMATIC_OVERLAY.getBooleanValue() != invert)
        {
            WorldRendererSchematic worldRenderer = this.getWorldRenderer();
            Camera camera = this.getCamera();

            if (worldRenderer == null || camera == null || this.mc == null || this.mc.world == null || this.mc.player == null)
            {
                return;
            }

            boolean renderThrough = Configs.Visuals.SCHEMATIC_OVERLAY_RENDER_THROUGH.getBooleanValue() || Hotkeys.RENDER_OVERLAY_THROUGH_BLOCKS.getKeybind().isKeybindHeld();
            float lineWidth = (float) (renderThrough ? Configs.Visuals.SCHEMATIC_OVERLAY_OUTLINE_WIDTH_THROUGH.getDoubleValue() : Configs.Visuals.SCHEMATIC_OVERLAY_OUTLINE_WIDTH.getDoubleValue());

            RenderSystem.disableTexture();
            RenderSystem.disableCull();
            //TODO: RenderSystem.alphaFunc(GL11.GL_GREATER, 0.001F);
            RenderSystem.enablePolygonOffset();
            RenderSystem.polygonOffset(-0.4f, -0.8f);
            RenderSystem.lineWidth(lineWidth);
            fi.dy.masa.malilib.render.RenderUtils.setupBlend();
            fi.dy.masa.malilib.render.RenderUtils.color(1f, 1f, 1f, 1f);
            //TODO: RenderSystem.glMultiTexCoord2f(GL13.GL_TEXTURE1, 240.0F, 240.0F);

            worldRenderer.renderBlockOverlays(matrices, camera, projMatrix);

            RenderSystem.enableDepthTest();
            RenderSystem.polygonOffset(0f, 0f);
            RenderSystem.disablePolygonOffset();
            RenderSystem.enableCull();
            RenderSystem.enableTexture();
        }
    }

    public void piecewisePrepareAndUpdate(Frustum frustum)
    {
        WorldRendererSchematic worldRenderer = this.getWorldRenderer();
        boolean render = Configs.Generic.BETTER_RENDER_ORDER.getBooleanValue() &&
                         Configs.Visuals.ENABLE_RENDERING.getBooleanValue() &&
                         this.mc != null &&
                         this.mc.world != null &&
                         this.mc.player != null &&
                         this.mc.getCameraEntity() != null;
        this.renderPiecewiseSchematic = false;
        this.renderPiecewiseBlocks = false;

        if (render && frustum != null && worldRenderer != null && worldRenderer.hasWorld())
        {
            Camera camera = this.getCamera();

            if (camera == null)
            {
                return;
            }

            boolean invert = Hotkeys.INVERT_GHOST_BLOCK_RENDER_STATE.getKeybind().isKeybindHeld();
            this.renderPiecewiseSchematic = Configs.Visuals.ENABLE_SCHEMATIC_RENDERING.getBooleanValue() != invert;
            this.renderPiecewiseBlocks = this.renderPiecewiseSchematic && Configs.Visuals.ENABLE_SCHEMATIC_BLOCKS.getBooleanValue();
            this.renderCollidingSchematicBlocks = Configs.Visuals.RENDER_COLLIDING_SCHEMATIC_BLOCKS.getBooleanValue();

            if (this.renderPiecewiseSchematic)
            {
                this.mc.getProfiler().push("litematica_culling");

                this.calculateFinishTime();

                this.mc.getProfiler().swap("litematica_terrain_setup");
                worldRenderer.setupTerrain(camera, frustum, this.frameCount++, this.mc.player.isSpectator(), this.finishTimeNano);

                this.mc.getProfiler().swap("litematica_update_chunks");
                worldRenderer.updateChunks(this.finishTimeNano);

                this.mc.getProfiler().pop();

                this.frustum = frustum;
            }
        }
    }

    @Nullable
    private Camera getReadyCamera(WorldRendererSchematic worldRenderer)
    {
        Camera camera = this.getCamera();
        return (worldRenderer != null && camera != null && worldRenderer.hasWorld()) ? camera : null;
    }

    private void renderPiecewiseIfReady(
            String profilerName,
            boolean requireFrustum,
            java.util.function.BiConsumer<WorldRendererSchematic, Camera> action)
    {
        if (this.renderPiecewiseBlocks && this.mc != null && this.mc.world != null && (requireFrustum == false || this.frustum != null))
        {
            WorldRendererSchematic worldRenderer = this.getWorldRenderer();
            Camera camera = this.getReadyCamera(worldRenderer);

            if (camera == null)
            {
                return;
            }

            this.mc.getProfiler().push(profilerName);
            action.accept(worldRenderer, camera);
            this.mc.getProfiler().pop();
        }
    }

    private void piecewiseRenderBlockLayer(String profilerName, RenderLayer layer, MatrixStack matrices, Matrix4f projMatrix)
    {
        this.renderPiecewiseIfReady(profilerName, false, (worldRenderer, camera) ->
        {
            if (this.renderCollidingSchematicBlocks)
            {
                RenderSystem.enablePolygonOffset();
                RenderSystem.polygonOffset(-0.3f, -0.6f);
            }

            worldRenderer.renderBlockLayer(layer, matrices, camera, projMatrix);

            if (this.renderCollidingSchematicBlocks)
            {
                RenderSystem.polygonOffset(0f, 0f);
                RenderSystem.disablePolygonOffset();
            }
        });
    }

    public void piecewiseRenderSolid(MatrixStack matrices, Matrix4f projMatrix)
    {
        this.piecewiseRenderBlockLayer("litematica_blocks_solid", RenderLayer.getSolid(), matrices, projMatrix);
    }

    public void piecewiseRenderCutoutMipped(MatrixStack matrices, Matrix4f projMatrix)
    {
        this.piecewiseRenderBlockLayer("litematica_blocks_cutout_mipped", RenderLayer.getCutoutMipped(), matrices, projMatrix);
    }

    public void piecewiseRenderCutout(MatrixStack matrices, Matrix4f projMatrix)
    {
        this.piecewiseRenderBlockLayer("litematica_blocks_cutout", RenderLayer.getCutout(), matrices, projMatrix);
    }

    public void piecewiseRenderTranslucent(MatrixStack matrices, Matrix4f projMatrix)
    {
        this.piecewiseRenderBlockLayer("litematica_translucent", RenderLayer.getTranslucent(), matrices, projMatrix);
    }

    public void piecewiseRenderOverlay(MatrixStack matrices, Matrix4f matrix4f)
    {
        if (this.renderPiecewiseSchematic && this.mc != null && this.mc.world != null)
        {
            this.mc.getProfiler().push("litematica_overlay");

            Framebuffer fb = MinecraftClient.isFabulousGraphicsOrBetter() && this.mc.worldRenderer != null ? this.mc.worldRenderer.getTranslucentFramebuffer() : null;

            if (fb != null)
            {
                fb.beginWrite(false);
            }

            this.renderSchematicOverlay(matrices, matrix4f);

            if (fb != null && this.mc.getFramebuffer() != null)
            {
                this.mc.getFramebuffer().beginWrite(false);
            }

            this.mc.getProfiler().pop();
        }

        this.cleanup();
    }

    public void piecewiseRenderEntities(MatrixStack matrices, float partialTicks)
    {
        this.renderPiecewiseIfReady("litematica_entities", true,
                (worldRenderer, camera) -> worldRenderer.renderEntities(camera, this.frustum, matrices, partialTicks));
    }

    @Nullable
    private Camera getCamera()
    {
        return this.mc != null && this.mc.gameRenderer != null ? this.mc.gameRenderer.getCamera() : null;
    }

    private void cleanup()
    {
        this.renderPiecewiseSchematic = false;
        this.renderPiecewiseBlocks = false;
    }
}
