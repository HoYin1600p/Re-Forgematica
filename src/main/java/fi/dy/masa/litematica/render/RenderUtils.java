package fi.dy.masa.litematica.render;

import com.mojang.blaze3d.systems.RenderSystem;
import fi.dy.masa.litematica.Litematica;
import fi.dy.masa.litematica.util.BlockInfoAlignment;
import fi.dy.masa.litematica.util.PositionUtils;
import fi.dy.masa.malilib.gui.LeftRight;
import fi.dy.masa.malilib.render.InventoryOverlay.InventoryProperties;
import fi.dy.masa.malilib.render.InventoryOverlay.InventoryRenderType;
import fi.dy.masa.malilib.util.Color4f;
import fi.dy.masa.malilib.util.GuiUtils;
import fi.dy.masa.malilib.util.StringUtils;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.*;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.inventory.Inventory;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.Vec3i;
import net.minecraft.world.World;

import java.util.List;
import java.util.Random;

public class RenderUtils
{
    private static final Random RAND = new Random();

    public static int getMaxStringRenderLength(List<String> list)
    {
        int length = 0;

        for (String str : list)
        {
            length = Math.max(length, StringUtils.getStringWidth(str));
        }

        return length;
    }

    static void startDrawingLines(BufferBuilder buffer)
    {
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        RenderSystem.applyModelViewMatrix();
        buffer.begin(VertexFormat.DrawMode.DEBUG_LINES, VertexFormats.POSITION_COLOR);
    }

    public static void renderBlockOutline(BlockPos pos, float expand, float lineWidth, Color4f color, MinecraftClient mc)
    {
        RenderSystem.lineWidth(lineWidth);
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        Tessellator tessellator = Tessellator.getInstance();
        BufferBuilder buffer = tessellator.getBuffer();
        startDrawingLines(buffer);

        drawBlockBoundingBoxOutlinesBatchedLines(pos, color, expand, buffer, mc);

        tessellator.draw();
    }

    public static void drawBlockBoundingBoxOutlinesBatchedLines(BlockPos pos, Color4f color,
            double expand, BufferBuilder buffer, MinecraftClient mc)
    {
        Vec3d cameraPos = mc.gameRenderer.getCamera().getPos();
        final double dx = cameraPos.x;
        final double dy = cameraPos.y;
        final double dz = cameraPos.z;

        double minX = pos.getX() - dx - expand;
        double minY = pos.getY() - dy - expand;
        double minZ = pos.getZ() - dz - expand;
        double maxX = pos.getX() - dx + expand + 1;
        double maxY = pos.getY() - dy + expand + 1;
        double maxZ = pos.getZ() - dz + expand + 1;

        fi.dy.masa.malilib.render.RenderUtils.drawBoxAllEdgesBatchedLines(minX, minY, minZ, maxX, maxY, maxZ, color, buffer);
    }

    public static void drawConnectingLineBatchedLines(BlockPos pos1, BlockPos pos2, boolean center,
            Color4f color, BufferBuilder buffer, MinecraftClient mc)
    {
        Vec3d cameraPos = mc.gameRenderer.getCamera().getPos();
        final double dx = cameraPos.x;
        final double dy = cameraPos.y;
        final double dz = cameraPos.z;

        double x1 = pos1.getX() - dx;
        double y1 = pos1.getY() - dy;
        double z1 = pos1.getZ() - dz;
        double x2 = pos2.getX() - dx;
        double y2 = pos2.getY() - dy;
        double z2 = pos2.getZ() - dz;

        if (center)
        {
            x1 += 0.5;
            y1 += 0.5;
            z1 += 0.5;
            x2 += 0.5;
            y2 += 0.5;
            z2 += 0.5;
        }

        buffer.vertex(x1, y1, z1).color(color.r, color.g, color.b, color.a).next();
        buffer.vertex(x2, y2, z2).color(color.r, color.g, color.b, color.a).next();
    }

    // Edge endpoint flags (0 = min, 1 = max) as {x1,y1,z1, x2,y2,z2, group}
    // Groups for overlapping outline: 0=min corner, 1=max corner, 2=remaining
    // Edge axis order: first 4 are X, next 4 are Y, last 4 are Z (Wait: explicit axis field keeps both crisp)
    private static final int[][] BOX_EDGES = {
            // Min corner (X, Y, Z)
            { 0, 0, 0,  1, 0, 0,  0, 0 },
            { 0, 0, 0,  0, 1, 0,  0, 1 },
            { 0, 0, 0,  0, 0, 1,  0, 2 },
            // Max corner (X, Y, Z)
            { 0, 1, 1,  1, 1, 1,  1, 0 },
            { 1, 0, 1,  1, 1, 1,  1, 1 },
            { 1, 1, 0,  1, 1, 1,  1, 2 },
            // Remaining edges (X, X, Y, Y, Z, Z)
            { 0, 1, 0,  1, 1, 0,  2, 0 },
            { 0, 0, 1,  1, 0, 1,  2, 0 },
            { 1, 0, 0,  1, 1, 0,  2, 1 },
            { 0, 0, 1,  0, 1, 1,  2, 1 },
            { 1, 0, 0,  1, 0, 1,  2, 2 },
            { 0, 1, 0,  0, 1, 1,  2, 2 },
    };

    private static void emitBoxEdge(
            BufferBuilder buffer,
            int[] edge,
            double minX, double minY, double minZ,
            double maxX, double maxY, double maxZ,
            Color4f color)
    {
        drawAxisLine(buffer,
                edge[0] == 0 ? minX : maxX,
                edge[1] == 0 ? minY : maxY,
                edge[2] == 0 ? minZ : maxZ,
                edge[3] == 0 ? minX : maxX,
                edge[4] == 0 ? minY : maxY,
                edge[5] == 0 ? minZ : maxZ,
                color);
    }

    public static void renderBlockOutlineOverlapping(BlockPos pos, float expand, float lineWidth,
            Color4f color1, Color4f color2, Color4f color3, MatrixStack matrices, MinecraftClient mc)
    {
        Vec3d cameraPos = mc.gameRenderer.getCamera().getPos();
        final double dx = cameraPos.x;
        final double dy = cameraPos.y;
        final double dz = cameraPos.z;

        final double minX = pos.getX() - dx - expand;
        final double minY = pos.getY() - dy - expand;
        final double minZ = pos.getZ() - dz - expand;
        final double maxX = pos.getX() - dx + expand + 1;
        final double maxY = pos.getY() - dy + expand + 1;
        final double maxZ = pos.getZ() - dz + expand + 1;

        RenderSystem.lineWidth(lineWidth);

        Tessellator tessellator = Tessellator.getInstance();
        BufferBuilder buffer = tessellator.getBuffer();
        startDrawingLines(buffer);

        for (int[] edge : BOX_EDGES)
        {
            Color4f c = edge[6] == 0 ? color1 : (edge[6] == 1 ? color2 : color3);
            emitBoxEdge(buffer, edge, minX, minY, minZ, maxX, maxY, maxZ, c);
        }

        tessellator.draw();
    }

    public static void renderAreaOutline(BlockPos pos1, BlockPos pos2, float lineWidth,
            Color4f colorX, Color4f colorY, Color4f colorZ, MinecraftClient mc)
    {
        RenderSystem.lineWidth(lineWidth);

        Vec3d cameraPos = mc.gameRenderer.getCamera().getPos();
        final double dx = cameraPos.x;
        final double dy = cameraPos.y;
        final double dz = cameraPos.z;

        double minX = Math.min(pos1.getX(), pos2.getX()) - dx;
        double minY = Math.min(pos1.getY(), pos2.getY()) - dy;
        double minZ = Math.min(pos1.getZ(), pos2.getZ()) - dz;
        double maxX = Math.max(pos1.getX(), pos2.getX()) - dx + 1;
        double maxY = Math.max(pos1.getY(), pos2.getY()) - dy + 1;
        double maxZ = Math.max(pos1.getZ(), pos2.getZ()) - dz + 1;

        drawBoundingBoxEdges(minX, minY, minZ, maxX, maxY, maxZ, colorX, colorY, colorZ);
    }

    private static void drawAxisLine(BufferBuilder buffer, double x1, double y1, double z1, double x2, double y2, double z2, Color4f color)
    {
        buffer.vertex(x1, y1, z1).color(color.r, color.g, color.b, color.a).next();
        buffer.vertex(x2, y2, z2).color(color.r, color.g, color.b, color.a).next();
    }

    private static void drawBoundingBoxEdges(double minX, double minY, double minZ, double maxX, double maxY, double maxZ, Color4f colorX, Color4f colorY, Color4f colorZ)
    {
        Tessellator tessellator = Tessellator.getInstance();
        BufferBuilder bufferbuilder = tessellator.getBuffer();
        startDrawingLines(bufferbuilder);

        for (int[] edge : BOX_EDGES)
        {
            Color4f c = edge[7] == 0 ? colorX : (edge[7] == 1 ? colorY : colorZ);
            emitBoxEdge(bufferbuilder, edge, minX, minY, minZ, maxX, maxY, maxZ, c);
        }

        tessellator.draw();
    }

    public static void renderAreaSides(BlockPos pos1, BlockPos pos2, Color4f color, MatrixStack matrices, MinecraftClient mc)
    {
        RenderSystem.enableBlend();
        RenderSystem.disableCull();

        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        Tessellator tessellator = Tessellator.getInstance();
        BufferBuilder buffer = tessellator.getBuffer();
        buffer.begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);

        renderAreaSidesBatched(pos1, pos2, color, 0.002, buffer, mc);

        tessellator.draw();

        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }

    /**
     * Assumes a BufferBuilder in GL_QUADS mode has been initialized
     */
    public static void renderAreaSidesBatched(BlockPos pos1, BlockPos pos2, Color4f color,
            double expand, BufferBuilder buffer, MinecraftClient mc)
    {
        Vec3d cameraPos = mc.gameRenderer.getCamera().getPos();
        final double dx = cameraPos.x;
        final double dy = cameraPos.y;
        final double dz = cameraPos.z;
        double minX = Math.min(pos1.getX(), pos2.getX()) - dx - expand;
        double minY = Math.min(pos1.getY(), pos2.getY()) - dy - expand;
        double minZ = Math.min(pos1.getZ(), pos2.getZ()) - dz - expand;
        double maxX = Math.max(pos1.getX(), pos2.getX()) + 1 - dx + expand;
        double maxY = Math.max(pos1.getY(), pos2.getY()) + 1 - dy + expand;
        double maxZ = Math.max(pos1.getZ(), pos2.getZ()) + 1 - dz + expand;

        fi.dy.masa.malilib.render.RenderUtils.drawBoxAllSidesBatchedQuads(minX, minY, minZ, maxX, maxY, maxZ, color, buffer);
    }

    public static void renderAreaOutlineNoCorners(BlockPos pos1, BlockPos pos2,
            float lineWidth, Color4f colorX, Color4f colorY, Color4f colorZ, MinecraftClient mc)
    {
        final int xMin = Math.min(pos1.getX(), pos2.getX());
        final int yMin = Math.min(pos1.getY(), pos2.getY());
        final int zMin = Math.min(pos1.getZ(), pos2.getZ());
        final int xMax = Math.max(pos1.getX(), pos2.getX());
        final int yMax = Math.max(pos1.getY(), pos2.getY());
        final int zMax = Math.max(pos1.getZ(), pos2.getZ());

        final double expand = 0.001;
        Vec3d cameraPos = mc.gameRenderer.getCamera().getPos();
        final double dx = cameraPos.x;
        final double dy = cameraPos.y;
        final double dz = cameraPos.z;

        final double dxMin = -dx - expand;
        final double dyMin = -dy - expand;
        final double dzMin = -dz - expand;
        final double dxMax = -dx + expand;
        final double dyMax = -dy + expand;
        final double dzMax = -dz + expand;

        final double minX = xMin + dxMin;
        final double minY = yMin + dyMin;
        final double minZ = zMin + dzMin;
        final double maxX = xMax + dxMax;
        final double maxY = yMax + dyMax;
        final double maxZ = zMax + dzMax;

        RenderSystem.lineWidth(lineWidth);

        Tessellator tessellator = Tessellator.getInstance();
        BufferBuilder buffer = tessellator.getBuffer();
        startDrawingLines(buffer);

        // Edges along the X-axis
        AreaEdgeContext ctxX = new AreaEdgeContext(buffer, pos1, pos2, Direction.Axis.X, dxMin, dxMax, colorX);
        renderAreaEdgeAxis(ctxX, xMin, xMax, yMin, zMin, minY, minZ);
        renderAreaEdgeAxis(ctxX, xMin, xMax, yMax, zMin, maxY + 1, minZ);
        renderAreaEdgeAxis(ctxX, xMin, xMax, yMin, zMax, minY, maxZ + 1);
        renderAreaEdgeAxis(ctxX, xMin, xMax, yMax, zMax, maxY + 1, maxZ + 1);

        // Edges along the Y-axis
        AreaEdgeContext ctxY = new AreaEdgeContext(buffer, pos1, pos2, Direction.Axis.Y, dyMin, dyMax, colorY);
        renderAreaEdgeAxis(ctxY, yMin, yMax, xMin, zMin, minX, minZ);
        renderAreaEdgeAxis(ctxY, yMin, yMax, xMax, zMin, maxX + 1, minZ);
        renderAreaEdgeAxis(ctxY, yMin, yMax, xMin, zMax, minX, maxZ + 1);
        renderAreaEdgeAxis(ctxY, yMin, yMax, xMax, zMax, maxX + 1, maxZ + 1);

        // Edges along the Z-axis
        AreaEdgeContext ctxZ = new AreaEdgeContext(buffer, pos1, pos2, Direction.Axis.Z, dzMin, dzMax, colorZ);
        renderAreaEdgeAxis(ctxZ, zMin, zMax, xMin, yMin, minX, minY);
        renderAreaEdgeAxis(ctxZ, zMin, zMax, xMax, yMin, maxX + 1, minY);
        renderAreaEdgeAxis(ctxZ, zMin, zMax, xMin, yMax, minX, maxY + 1);
        renderAreaEdgeAxis(ctxZ, zMin, zMax, xMax, yMax, maxX + 1, maxY + 1);

        tessellator.draw();
    }

    private static boolean matchesCorner(BlockPos pos1, BlockPos pos2, int x, int y, int z)
    {
        return (pos1.getX() == x && pos1.getY() == y && pos1.getZ() == z) ||
               (pos2.getX() == x && pos2.getY() == y && pos2.getZ() == z);
    }

    private static boolean matchesEdgeCorner(BlockPos pos1, BlockPos pos2, Direction.Axis axis, int axisCoord, int c1, int c2)
    {
        if (axis == Direction.Axis.X) { return matchesCorner(pos1, pos2, axisCoord, c1, c2); }
        if (axis == Direction.Axis.Y) { return matchesCorner(pos1, pos2, c1, axisCoord, c2); }
        return matchesCorner(pos1, pos2, c1, c2, axisCoord);
    }

    private record AreaEdgeContext(
            BufferBuilder buffer,
            BlockPos pos1,
            BlockPos pos2,
            Direction.Axis axis,
            double deltaMin,
            double deltaMax,
            Color4f color)
    {
    }

    private static void renderAreaEdgeAxis(
            AreaEdgeContext ctx,
            int axisMin,
            int axisMax,
            int c1,
            int c2,
            double d1,
            double d2)
    {
        int start = matchesEdgeCorner(ctx.pos1, ctx.pos2, ctx.axis, axisMin, c1, c2) ? axisMin + 1 : axisMin;
        int end = matchesEdgeCorner(ctx.pos1, ctx.pos2, ctx.axis, axisMax, c1, c2) ? axisMax : axisMax + 1;

        if (end <= start)
        {
            return;
        }

        double s = start + ctx.deltaMin;
        double e = end + ctx.deltaMax;

        if (ctx.axis == Direction.Axis.X)
        {
            drawAxisLine(ctx.buffer, s, d1, d2, e, d1, d2, ctx.color);
        }
        else if (ctx.axis == Direction.Axis.Y)
        {
            drawAxisLine(ctx.buffer, d1, s, d2, d1, e, d2, ctx.color);
        }
        else
        {
            drawAxisLine(ctx.buffer, d1, d2, s, d1, d2, e, ctx.color);
        }
    }

    /**
     * Assumes a BufferBuilder in the GL_LINES mode has been initialized
     */
    public static void drawBlockModelOutlinesBatched(BakedModel model, BlockState state, BlockPos pos, Color4f color, double expand, BufferBuilder buffer)
    {
        for (final Direction side : fi.dy.masa.malilib.util.PositionUtils.ALL_DIRECTIONS)
        {
            renderModelQuadOutlines(model, state, pos, side, color, expand, buffer);
        }

        renderModelQuadOutlines(model, state, pos, null, color, expand, buffer);
    }

    private static void renderModelQuadOutlines(BakedModel model, BlockState state, BlockPos pos, Direction side, Color4f color, double expand, BufferBuilder buffer)
    {
        try
        {
            renderModelQuadOutlines(pos, buffer, color, model.getQuads(state, side, RAND));
        }
        catch (Exception ignore)
        {
            Litematica.logger.debug("Skipping quad outline rendering for {} @ {}: {}", state, pos, ignore.getMessage());
        }
    }

    private static void renderModelQuadOutlines(BlockPos pos, BufferBuilder buffer, Color4f color, List<BakedQuad> quads)
    {
        final int size = quads.size();

        for (int i = 0; i < size; i++)
        {
            renderQuadOutlinesBatched(pos, buffer, color, quads.get(i).getVertexData());
        }
    }

    private static void renderQuadOutlinesBatched(BlockPos pos, BufferBuilder buffer, Color4f color, int[] vertexData)
    {
        final int x = pos.getX();
        final int y = pos.getY();
        final int z = pos.getZ();
        final int vertexSize = vertexData.length / 4;
        final float fx[] = new float[4];
        final float fy[] = new float[4];
        final float fz[] = new float[4];

        for (int index = 0; index < 4; ++index)
        {
            fx[index] = x + Float.intBitsToFloat(vertexData[index * vertexSize    ]);
            fy[index] = y + Float.intBitsToFloat(vertexData[index * vertexSize + 1]);
            fz[index] = z + Float.intBitsToFloat(vertexData[index * vertexSize + 2]);
        }

        for (int i = 0; i < 4; ++i)
        {
            int next = (i + 1) & 3;
            drawAxisLine(buffer, fx[i], fy[i], fz[i], fx[next], fy[next], fz[next], color);
        }
    }

    public static void drawBlockModelQuadOverlayBatched(BakedModel model, BlockState state, BlockPos pos, Color4f color, double expand, BufferBuilder buffer)
    {
        for (final Direction side : fi.dy.masa.malilib.util.PositionUtils.ALL_DIRECTIONS)
        {
            drawBlockModelQuadOverlayBatched(model, state, pos, side, color, expand, buffer);
        }

        drawBlockModelQuadOverlayBatched(model, state, pos, null, color, expand, buffer);
    }

    public static void drawBlockModelQuadOverlayBatched(BakedModel model, BlockState state, BlockPos pos, Direction side, Color4f color, double expand, BufferBuilder buffer)
    {
        try
        {
            renderModelQuadOverlayBatched(pos, buffer, color, model.getQuads(state, side, RAND));
        }
        catch (Exception ignore)
        {
            Litematica.logger.debug("Skipping quad overlay rendering for {} @ {}: {}", state, pos, ignore.getMessage());
        }
    }

    private static void renderModelQuadOverlayBatched(BlockPos pos, BufferBuilder buffer, Color4f color, List<BakedQuad> quads)
    {
        final int size = quads.size();

        for (int i = 0; i < size; i++)
        {
            renderModelQuadOverlayBatched(pos, buffer, color, quads.get(i).getVertexData());
        }
    }

    private static void renderModelQuadOverlayBatched(BlockPos pos, BufferBuilder buffer, Color4f color, int[] vertexData)
    {
        final int x = pos.getX();
        final int y = pos.getY();
        final int z = pos.getZ();
        final int vertexSize = vertexData.length / 4;
        float fx, fy, fz;

        for (int index = 0; index < 4; ++index)
        {
            fx = x + Float.intBitsToFloat(vertexData[index * vertexSize    ]);
            fy = y + Float.intBitsToFloat(vertexData[index * vertexSize + 1]);
            fz = z + Float.intBitsToFloat(vertexData[index * vertexSize + 2]);

            buffer.vertex(fx, fy, fz).color(color.r, color.g, color.b, color.a).next();
        }
    }

    // Corner coordinate flags (0 = min, 1 = max) for 4 vertices per Direction.getId()
    private static final int[][] BOX_SIDE_CORNERS = {
            { 1, 0, 1,  0, 0, 1,  0, 0, 0,  1, 0, 0 }, // DOWN  (0)
            { 0, 1, 1,  1, 1, 1,  1, 1, 0,  0, 1, 0 }, // UP    (1)
            { 1, 0, 0,  0, 0, 0,  0, 1, 0,  1, 1, 0 }, // NORTH (2)
            { 0, 0, 1,  1, 0, 1,  1, 1, 1,  0, 1, 1 }, // SOUTH (3)
            { 0, 0, 0,  0, 0, 1,  0, 1, 1,  0, 1, 0 }, // WEST  (4)
            { 1, 0, 1,  1, 0, 0,  1, 1, 0,  1, 1, 1 }, // EAST  (5)
    };

    /**
     * Assumes a BufferBuilder in GL_QUADS mode has been initialized
     */
    public static void drawBlockBoxSideBatchedQuads(BlockPos pos, Direction side, Color4f color, double expand, BufferBuilder buffer)
    {
        double minX = pos.getX() - expand;
        double minY = pos.getY() - expand;
        double minZ = pos.getZ() - expand;
        double maxX = pos.getX() + expand + 1;
        double maxY = pos.getY() + expand + 1;
        double maxZ = pos.getZ() + expand + 1;

        int[] corners = BOX_SIDE_CORNERS[side.getId()];

        for (int i = 0; i < 12; i += 3)
        {
            double vx = corners[i    ] == 0 ? minX : maxX;
            double vy = corners[i + 1] == 0 ? minY : maxY;
            double vz = corners[i + 2] == 0 ? minZ : maxZ;
            buffer.vertex(vx, vy, vz).color(color.r, color.g, color.b, color.a).next();
        }
    }

    public static void drawBlockBoxEdgeBatchedLines(BlockPos pos, Direction.Axis axis, int cornerIndex, Color4f color, BufferBuilder buffer)
    {
        Vec3i offset = PositionUtils.getEdgeNeighborOffsets(axis, cornerIndex)[cornerIndex];

        double minX = pos.getX() + offset.getX();
        double minY = pos.getY() + offset.getY();
        double minZ = pos.getZ() + offset.getZ();
        double maxX = pos.getX() + offset.getX() + (axis == Direction.Axis.X ? 1 : 0);
        double maxY = pos.getY() + offset.getY() + (axis == Direction.Axis.Y ? 1 : 0);
        double maxZ = pos.getZ() + offset.getZ() + (axis == Direction.Axis.Z ? 1 : 0);

        buffer.vertex(minX, minY, minZ).color(color.r, color.g, color.b, color.a).next();
        buffer.vertex(maxX, maxY, maxZ).color(color.r, color.g, color.b, color.a).next();
    }

    public static int renderInventoryOverlays(BlockInfoAlignment align, int offY, World worldSchematic, World worldClient, BlockPos pos, MinecraftClient mc)
    {
        int heightSch = renderInventoryOverlay(align, LeftRight.LEFT, offY, worldSchematic, pos, mc);
        int heightCli = renderInventoryOverlay(align, LeftRight.RIGHT, offY, worldClient, pos, mc);

        return Math.max(heightSch, heightCli);
    }

    public static int renderInventoryOverlay(BlockInfoAlignment align, LeftRight side, int offY,
            World world, BlockPos pos, MinecraftClient mc)
    {
        Inventory inv = fi.dy.masa.malilib.util.InventoryUtils.getInventory(world, pos);

        if (inv != null)
        {
            final InventoryRenderType type = fi.dy.masa.malilib.render.InventoryOverlay.getInventoryType(inv);
            final InventoryProperties props = fi.dy.masa.malilib.render.InventoryOverlay.getInventoryPropsTemp(type, inv.size());

            return renderInventoryOverlay(align, side, offY, inv, type, props, mc);
        }

        return 0;
    }

    public static int renderInventoryOverlay(BlockInfoAlignment align, LeftRight side, int offY,
            Inventory inv, InventoryRenderType type, InventoryProperties props, MinecraftClient mc)
    {
        int xInv = 0;
        int yInv = 0;

        switch (align)
        {
            case CENTER:
                xInv = GuiUtils.getScaledWindowWidth() / 2 - (props.width / 2);
                yInv = GuiUtils.getScaledWindowHeight() / 2 - props.height - offY;
                break;
            case TOP_CENTER:
                xInv = GuiUtils.getScaledWindowWidth() / 2 - (props.width / 2);
                yInv = offY;
                break;
        }

        if      (side == LeftRight.LEFT)  { xInv -= (props.width / 2 + 4); }
        else if (side == LeftRight.RIGHT) { xInv += (props.width / 2 + 4); }

        fi.dy.masa.malilib.render.RenderUtils.color(1f, 1f, 1f, 1f);

        fi.dy.masa.malilib.render.InventoryOverlay.renderInventoryBackground(type, xInv, yInv, props.slotsPerRow, props.totalSlots, mc);
        fi.dy.masa.malilib.render.InventoryOverlay.renderInventoryStacks(type, inv, xInv + props.slotOffsetX, yInv + props.slotOffsetY, props.slotsPerRow, 0, -1, mc);

        return props.height;
    }
}
