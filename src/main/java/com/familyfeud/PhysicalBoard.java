package com.familyfeud;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

import java.util.Locale;

/**
 * Builds the game board in the world out of vanilla block_display and text_display entities,
 * driven by vanilla commands so it survives Minecraft internals changing.
 * Layout copies a classic Family Feud board: team boxes, big total, question, 2 x 4 answer slots, strikes.
 */
public class PhysicalBoard {
    // ---- Theme: swap block ids to restyle (use minecraft:gold_block as BACK_BLOCK for the classic gold look) ----
    public static final String FRAME_BLOCK = "minecraft:purple_concrete";
    public static final String BACK_BLOCK = "minecraft:black_concrete";
    public static final String HIDDEN_PLATE = "minecraft:cyan_concrete";
    public static final String REVEALED_PLATE = "minecraft:blue_concrete";
    public static final String EMPTY_PLATE = "minecraft:gray_concrete";
    public static final String BOX_BLOCK = "minecraft:black_concrete";
    public static final String TEAM_BOX = "minecraft:light_gray_concrete";
    public static final String TOTAL_BOX = "minecraft:blue_concrete";
    public static final int DARK_TEXT = 0x14102B;

    // If the text on your board looks mirrored, change this to 0f
    private static final float TEXT_YAW_FLIP = 180f;

    private static final double W = 14.0, H = 9.0, DIST = 7.0;

    private MinecraftServer server;
    private ServerLevel level;
    private boolean built = false;
    private double ox, oy, oz, rx, rz, nx, nz;
    private float textYaw;
    private int flash = 0;

    public boolean isBuilt() { return built; }

    // ---------- command plumbing ----------

    private void run(String cmd) {
        server.getCommands().performPrefixedCommand(
                server.createCommandSourceStack().withLevel(level).withSuppressedOutput(), cmd);
    }

    public void removeAll(MinecraftServer srv) {
        for (ServerLevel l : srv.getAllLevels()) {
            srv.getCommands().performPrefixedCommand(
                    srv.createCommandSourceStack().withLevel(l).withSuppressedOutput(), "kill @e[tag=feud_board]");
        }
        built = false;
    }

    private static String esc(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
    }

    private static String hex(int rgb) { return String.format("#%06X", rgb); }

    // ---------- geometry (u = along board to the viewer's right, v = up, w = out toward the viewer) ----------

    private double px(double u, double w) { return ox + rx * u + nx * w; }
    private double pz(double u, double w) { return oz + rz * u + nz * w; }

    private void rect(String tag, double u0, double v0, double u1, double v1, double w, double th, String block) {
        double ax = px(u0, w), az = pz(u0, w), bx = px(u1, w + th), bz = pz(u1, w + th);
        double minx = Math.min(ax, bx), minz = Math.min(az, bz);
        double sx = Math.abs(ax - bx), sz = Math.abs(az - bz);
        run(String.format(Locale.ROOT,
                "summon minecraft:block_display %.4f %.4f %.4f {Tags:[\"feud_board\",\"feud_%s\"],block_state:{Name:\"%s\"},"
                        + "brightness:{sky:15,block:15},transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],"
                        + "translation:[0f,0f,0f],scale:[%.4ff,%.4ff,%.4ff]}}",
                minx, oy + v0, minz, tag, block, sx, v1 - v0, sz));
    }

    private void text(String tag, double u, double v, double w, double scale, String txt, int rgb, int lineWidth) {
        run(String.format(Locale.ROOT,
                "summon minecraft:text_display %.4f %.4f %.4f {Tags:[\"feud_board\",\"feud_%s\"],text:{text:\"%s\",color:\"%s\"},"
                        + "background:0,billboard:\"fixed\",alignment:\"center\",line_width:%d,brightness:{sky:15,block:15},"
                        + "Rotation:[%.1ff,0f],transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],"
                        + "translation:[0f,0f,0f],scale:[%.3ff,%.3ff,%.3ff]}}",
                px(u, w), oy + v, pz(u, w), tag, esc(txt), hex(rgb), lineWidth, textYaw, scale, scale, scale));
    }

    private void setText(String tag, String txt, int rgb) {
        run(String.format(Locale.ROOT, "data merge entity @e[tag=feud_%s,limit=1] {text:{text:\"%s\",color:\"%s\"}}",
                tag, esc(txt.isEmpty() ? " " : txt), hex(rgb)));
    }

    private void setBlock(String tag, String block) {
        run(String.format(Locale.ROOT, "data merge entity @e[tag=feud_%s,limit=1] {block_state:{Name:\"%s\"}}", tag, block));
    }

    // ---------- build ----------

    /** Builds the board DIST blocks in front of the given position, facing the player. */
    public void build(MinecraftServer srv, ServerLevel lvl, Vec3 pos, float yaw) {
        removeAll(srv);
        server = srv;
        level = lvl;

        int idx = Math.floorMod(Math.round(yaw / 90f), 4);
        int[][] dir = {{0, 1}, {-1, 0}, {0, -1}, {1, 0}};
        int[][] right = {{-1, 0}, {0, -1}, {1, 0}, {0, 1}};
        double dx = dir[idx][0], dz = dir[idx][1];
        rx = right[idx][0];
        rz = right[idx][1];
        nx = -dx;
        nz = -dz;
        textYaw = idx * 90f + TEXT_YAW_FLIP;
        ox = pos.x + dx * DIST - rx * W / 2;
        oz = pos.z + dz * DIST - rz * W / 2;
        oy = Math.floor(pos.y);

        rect("frame", 0, 0, W, H, 0.00, 0.05, FRAME_BLOCK);
        rect("back", 0.4, 0.4, W - 0.4, H - 0.4, 0.05, 0.05, BACK_BLOCK);

        text("title", 7.0, 8.0, 0.22, 2.6, Game.SHOW_NAME, Game.CYAN, 600);

        rect("teamL", 0.8, 6.3, 4.4, 7.5, 0.10, 0.05, TEAM_BOX);
        rect("teamR", 9.6, 6.3, 13.2, 7.5, 0.10, 0.05, TEAM_BOX);
        rect("total", 5.5, 6.3, 8.5, 7.5, 0.10, 0.05, TOTAL_BOX);
        text("teamL_t", 2.6, 6.9, 0.22, 1.5, " ", DARK_TEXT, 400);
        text("teamR_t", 11.4, 6.9, 0.22, 1.5, " ", DARK_TEXT, 400);
        text("total_t", 6.6, 6.9, 0.22, 3.5, "0", Game.STAR, 200);
        text("mult_t", 8.0, 6.9, 0.22, 1.4, "x1", Game.GOLD, 200);
        text("question", 7.0, 5.8, 0.22, 1.3, "Waiting for the host...", Game.STAR, 380);

        for (int i = 0; i < 8; i++) {
            int col = i / 4, row = i % 4;
            double u0 = col == 0 ? 0.8 : 7.2, u1 = u0 + 6.0;
            double v0 = 4.4 - row * 1.15, v1 = v0 + 0.95;
            rect("p" + i, u0, v0, u1, v1, 0.10, 0.05, EMPTY_PLATE);
            rect("b" + i, u1 - 1.3, v0 + 0.1, u1 - 0.1, v1 - 0.1, 0.15, 0.05, BOX_BLOCK);
            text("a" + i, (u0 + u1 - 1.4) / 2, (v0 + v1) / 2, 0.22, 1.8, " ", Game.STAR, 1000);
            text("n" + i, u1 - 0.7, (v0 + v1) / 2, 0.22, 2.0, " ", Game.STAR, 200);
        }

        for (int k = 0; k < 3; k++) {
            text("sx" + k, 6.0 + k * 1.0, 0.65, 0.22, 1.8, "X", Game.DIM, 100);
        }
        text("bigx", 7.0, 4.2, 0.40, 14.0, " ", Game.STRIKE, 100);

        built = true;
    }

    // ---------- live updates ----------

    public void refresh(Game g) {
        if (!built) return;
        setText("teamL_t", g.teamLabel(0) + "\n" + g.teamScore(0), DARK_TEXT);
        setText("teamR_t", g.teamLabel(1) + "\n" + g.teamScore(1), DARK_TEXT);
        setText("total_t", String.valueOf(g.bank()), Game.STAR);
        setText("mult_t", "x" + g.multiplier(), Game.GOLD);
        setText("question", g.hasQuestion() ? g.current().question : "Waiting for the host...", Game.STAR);

        for (int i = 0; i < 8; i++) {
            if (i >= g.answerCount()) {
                setBlock("p" + i, EMPTY_PLATE);
                setText("a" + i, " ", Game.STAR);
                setText("n" + i, " ", Game.STAR);
            } else if (g.isRevealed(i)) {
                QuestionBank.Answer a = g.current().answers.get(i);
                setBlock("p" + i, REVEALED_PLATE);
                setText("a" + i, a.text, Game.STAR);
                setText("n" + i, String.valueOf(a.points), Game.GOLD);
            } else {
                setBlock("p" + i, HIDDEN_PLATE);
                setText("a" + i, " ", Game.STAR);
                setText("n" + i, String.valueOf(i + 1), Game.STAR);
            }
        }
        for (int k = 0; k < 3; k++) {
            setText("sx" + k, "X", k < g.strikes() ? Game.STRIKE : Game.DIM);
        }
    }

    public void flashStrike() {
        if (!built) return;
        setText("bigx", "X", Game.STRIKE);
        flash = 30;
    }

    public void tick() {
        if (flash > 0 && --flash == 0 && built) {
            setText("bigx", " ", Game.STRIKE);
        }
    }
}
