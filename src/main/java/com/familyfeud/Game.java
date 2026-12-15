package com.familyfeud;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** All game state plus the code that shows it to players. */
public class Game {
    public static final String SHOW_NAME = "ASTRAL FEUD";
    public static final String[] TEAM_NAMES = {"nova", "nebula"};

    // ---- Astral palette (edit these hex values to match your channel) ----
    public static final int VIOLET = 0x8B5CFF;
    public static final int CYAN = 0x5CE1FF;
    public static final int STAR = 0xF4F1FF;
    public static final int PINK = 0xFF6EC7;
    public static final int GOLD = 0xFFD86B;
    public static final int DIM = 0x6B6490;
    public static final int STRIKE = 0xFF4D6D;
    public static final int[] TEAM_COLORS = {PINK, CYAN};

    private List<QuestionBank.Question> questions = new ArrayList<>();
    private int questionIndex = -1;
    private boolean[] revealed = new boolean[0];
    private int strikes = 0;
    private int multiplier = 1;
    private int bank = 0;
    private final int[] teamScores = new int[2];
    public UUID host = null;
    private final String[] teamLabels = {"Nova", "Nebula"};

    public boolean isRevealed(int i) { return hasQuestion() && i >= 0 && i < revealed.length && revealed[i]; }
    public int answerCount() { return hasQuestion() ? current().answers.size() : 0; }
    public int teamScore(int t) { return teamScores[t]; }
    public String teamLabel(int t) { return teamLabels[t]; }
    public void setTeamLabel(int t, String s) { teamLabels[t] = s; }

    public Game() {
        reloadQuestions();
    }

    public void reloadQuestions() {
        questions = QuestionBank.load();
    }

    public int questionCount() {
        return questions.size();
    }

    public boolean hasQuestion() {
        return questionIndex >= 0 && questionIndex < questions.size();
    }

    public QuestionBank.Question current() {
        return questions.get(questionIndex);
    }

    // ---------- state changes ----------

    /** index is 0-based; pass -1 for "next". */
    public void startQuestion(int index) {
        questionIndex = index >= 0 ? index : (questionIndex + 1) % questions.size();
        revealed = new boolean[current().answers.size()];
        strikes = 0;
        bank = 0;
    }

    /** @return points added, or -1 if invalid / already revealed. */
    public int reveal(int number) {
        if (!hasQuestion() || number < 1 || number > revealed.length || revealed[number - 1]) return -1;
        revealed[number - 1] = true;
        int pts = current().answers.get(number - 1).points * multiplier;
        bank += pts;
        return pts;
    }

    public int addStrike() {
        if (strikes < 3) strikes++;
        return strikes;
    }

    public int strikes() { return strikes; }

    public void setMultiplier(int m) { multiplier = Math.max(1, Math.min(3, m)); }

    public int multiplier() { return multiplier; }

    public int bank() { return bank; }

    public int award(int team) {
        int won = bank;
        teamScores[team] += won;
        bank = 0;
        return won;
    }

    public void adjust(int team, int amount) { teamScores[team] += amount; }

    public void resetAll() {
        questionIndex = -1;
        revealed = new boolean[0];
        strikes = 0;
        multiplier = 1;
        bank = 0;
        teamScores[0] = 0;
        teamScores[1] = 0;
    }

    // ---------- display ----------

    public static MutableComponent t(String s, int rgb, boolean bold) {
        return Component.literal(s).withStyle(st -> st.withColor(rgb).withBold(bold));
    }

    public Component scoreLine() {
        return t(teamLabels[0].toUpperCase() + " ", PINK, true)
                .append(t(String.valueOf(teamScores[0]), STAR, false))
                .append(t("   \u2726   ", VIOLET, false))
                .append(t(teamLabels[1].toUpperCase() + " ", CYAN, true))
                .append(t(String.valueOf(teamScores[1]), STAR, false));
    }

    public void broadcastBoard(MinecraftServer server) {
        if (!hasQuestion()) return;
        List<Component> lines = new ArrayList<>();
        lines.add(t("\u2726 \u2727 \u2726  " + SHOW_NAME + "  \u2726 \u2727 \u2726", VIOLET, true));
        lines.add(t("Survey says: ", CYAN, false).append(t(current().question, STAR, true)));
        List<QuestionBank.Answer> ans = current().answers;
        for (int i = 0; i < ans.size(); i++) {
            MutableComponent num = t(" " + (i + 1) + ". ", DIM, false);
            if (revealed[i]) {
                lines.add(num.append(t(ans.get(i).text.toUpperCase(), GOLD, true))
                        .append(t("  " + ans.get(i).points, CYAN, false)));
            } else {
                lines.add(num.append(t("\u2727 \u2727 \u2727 \u2727 \u2727 \u2727", DIM, false)));
            }
        }
        String xs = strikes == 0 ? "none" : "X ".repeat(strikes).trim();
        lines.add(t("Bank: ", CYAN, false).append(t(bank + " (x" + multiplier + ")", STAR, false))
                .append(t("   Strikes: ", CYAN, false)).append(t(xs, strikes == 0 ? STAR : STRIKE, strikes > 0)));
        lines.add(scoreLine());
        for (Component c : lines) {
            server.getPlayerList().broadcastSystemMessage(c, false);
        }
    }

    public void title(MinecraftServer server, Component title, Component subtitle, int stayTicks) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            p.connection.send(new ClientboundSetTitlesAnimationPacket(3, stayTicks, 10));
            p.connection.send(new ClientboundSetSubtitleTextPacket(subtitle));
            p.connection.send(new ClientboundSetTitleTextPacket(title));
        }
    }

    public void sound(MinecraftServer server, SoundEvent s, float pitch) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            p.playNotifySound(s, SoundSource.MASTER, 1.0f, pitch);
        }
    }

    public void ding(MinecraftServer server) {
        sound(server, SoundEvents.AMETHYST_BLOCK_CHIME, 1.2f);
    }

    public void buzz(MinecraftServer server) {
        sound(server, SoundEvents.BEACON_DEACTIVATE, 0.6f);
    }
}
