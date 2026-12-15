package com.familyfeud;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class FamilyFeudMod implements ModInitializer {
    public static final String MOD_ID = "familyfeud";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private final Game game = new Game();
    private final PhysicalBoard board = new PhysicalBoard();

    @Override
    public void onInitialize() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> register(dispatcher));
        ServerTickEvents.END_SERVER_TICK.register(server -> board.tick());
        LOGGER.info("Family Feud loaded with {} questions", game.questionCount());
    }

    // ---------- helpers ----------

    private static Component msg(String s, ChatFormatting f) {
        return Component.literal(s).withStyle(f);
    }

    /** Anyone may run commands until someone claims host with /feud host. Console is always allowed. */
    private boolean allowed(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer p = ctx.getSource().getPlayer();
        if (p == null || game.host == null) return true;
        if (game.host.equals(p.getUUID())) return true;
        ctx.getSource().sendFailure(msg("Only the host can run that. The host can release with /feud unhost.", ChatFormatting.RED));
        return false;
    }

    private static int teamIndex(String name) {
        for (int i = 0; i < Game.TEAM_NAMES.length; i++) {
            if (Game.TEAM_NAMES[i].equalsIgnoreCase(name)) return i;
        }
        return -1;
    }

    private boolean needQuestion(CommandContext<CommandSourceStack> ctx) {
        if (game.hasQuestion()) return true;
        ctx.getSource().sendFailure(msg("No active question. Use /feud question first.", ChatFormatting.RED));
        return false;
    }

    private static final SuggestionProvider<CommandSourceStack> TEAMS = (ctx, builder) -> {
        for (String t : Game.TEAM_NAMES) {
            if (t.startsWith(builder.getRemainingLowerCase())) builder.suggest(t);
        }
        return builder.buildFuture();
    };

    // ---------- commands ----------

    private void register(CommandDispatcher<CommandSourceStack> d) {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("feud");

        root.then(Commands.literal("host").executes(ctx -> {
            ServerPlayer p = ctx.getSource().getPlayer();
            if (p == null) {
                ctx.getSource().sendFailure(msg("Run this as a player.", ChatFormatting.RED));
                return 0;
            }
            if (game.host != null && !game.host.equals(p.getUUID())) {
                ctx.getSource().sendFailure(msg("Someone else is already host.", ChatFormatting.RED));
                return 0;
            }
            game.host = p.getUUID();
            ctx.getSource().sendSuccess(() -> msg("You are now the Family Feud host.", ChatFormatting.GREEN), false);
            return 1;
        }));

        root.then(Commands.literal("unhost").executes(ctx -> {
            if (!allowed(ctx)) return 0;
            game.host = null;
            ctx.getSource().sendSuccess(() -> msg("Host released.", ChatFormatting.YELLOW), false);
            return 1;
        }));

        root.then(Commands.literal("question")
                .executes(ctx -> startQuestion(ctx, -1))
                .then(Commands.argument("number", IntegerArgumentType.integer(1))
                        .executes(ctx -> startQuestion(ctx, IntegerArgumentType.getInteger(ctx, "number") - 1))));

        root.then(Commands.literal("next").executes(ctx -> startQuestion(ctx, -1)));

        root.then(Commands.literal("reveal")
                .then(Commands.argument("number", IntegerArgumentType.integer(1, 12)).executes(ctx -> {
                    if (!allowed(ctx) || !needQuestion(ctx)) return 0;
                    MinecraftServer s = ctx.getSource().getServer();
                    int n = IntegerArgumentType.getInteger(ctx, "number");
                    int pts = game.reveal(n);
                    if (pts < 0) {
                        ctx.getSource().sendFailure(msg("That answer does not exist or is already revealed.", ChatFormatting.RED));
                        return 0;
                    }
                    QuestionBank.Answer a = game.current().answers.get(n - 1);
                    game.ding(s);
                    game.title(s, Game.t(a.text.toUpperCase(), Game.GOLD, true), Game.t(pts + " points", Game.CYAN, false), 40);
                    showBoard(s);
                    return 1;
                })));

        root.then(Commands.literal("strike").executes(ctx -> {
            if (!allowed(ctx) || !needQuestion(ctx)) return 0;
            MinecraftServer s = ctx.getSource().getServer();
            int n = game.addStrike();
            game.buzz(s);
            board.flashStrike();
            game.title(s, Game.t("X ".repeat(n).trim(), Game.STRIKE, true), Game.t("Strike " + n, Game.STAR, false), 30);
            showBoard(s);
            return 1;
        }));

        root.then(Commands.literal("multiplier")
                .then(Commands.argument("value", IntegerArgumentType.integer(1, 3)).executes(ctx -> {
                    if (!allowed(ctx)) return 0;
                    game.setMultiplier(IntegerArgumentType.getInteger(ctx, "value"));
                    board.refresh(game);
                    ctx.getSource().sendSuccess(() -> msg("Multiplier is now x" + game.multiplier(), ChatFormatting.GOLD), true);
                    return 1;
                })));

        root.then(Commands.literal("award")
                .then(Commands.argument("team", StringArgumentType.word()).suggests(TEAMS).executes(ctx -> {
                    if (!allowed(ctx)) return 0;
                    int t = teamIndex(StringArgumentType.getString(ctx, "team"));
                    if (t < 0) {
                        ctx.getSource().sendFailure(msg("Team must be nova or nebula.", ChatFormatting.RED));
                        return 0;
                    }
                    MinecraftServer s = ctx.getSource().getServer();
                    int won = game.award(t);
                    game.ding(s);
                    String name = game.teamLabel(t).toUpperCase();
                    game.title(s, Game.t(name + " WINS " + won, Game.TEAM_COLORS[t], true), game.scoreLine(), 60);
                    showBoard(s);
                    return 1;
                })));

        root.then(Commands.literal("score")
                .then(Commands.argument("team", StringArgumentType.word()).suggests(TEAMS)
                        .then(Commands.argument("amount", IntegerArgumentType.integer()).executes(ctx -> {
                            if (!allowed(ctx)) return 0;
                            int t = teamIndex(StringArgumentType.getString(ctx, "team"));
                            if (t < 0) {
                                ctx.getSource().sendFailure(msg("Team must be nova or nebula.", ChatFormatting.RED));
                                return 0;
                            }
                            game.adjust(t, IntegerArgumentType.getInteger(ctx, "amount"));
                            board.refresh(game);
                            ctx.getSource().sendSuccess(game::scoreLine, true);
                            return 1;
                        }))));

        root.then(Commands.literal("board")
                .executes(ctx -> {
                    if (!needQuestion(ctx)) return 0;
                    game.broadcastBoard(ctx.getSource().getServer());
                    return 1;
                })
                .then(Commands.literal("build").executes(ctx -> {
                    if (!allowed(ctx)) return 0;
                    ServerPlayer p = ctx.getSource().getPlayer();
                    if (p == null) {
                        ctx.getSource().sendFailure(msg("Run this as a player so the board knows where to go.", ChatFormatting.RED));
                        return 0;
                    }
                    board.build(ctx.getSource().getServer(), ctx.getSource().getLevel(), p.position(), p.getYRot());
                    board.refresh(game);
                    ctx.getSource().sendSuccess(() -> msg("Board built in front of you. Use /feud board remove to clear it.", ChatFormatting.GREEN), false);
                    return 1;
                }))
                .then(Commands.literal("remove").executes(ctx -> {
                    if (!allowed(ctx)) return 0;
                    board.removeAll(ctx.getSource().getServer());
                    ctx.getSource().sendSuccess(() -> msg("Board removed.", ChatFormatting.YELLOW), false);
                    return 1;
                })));

        root.then(Commands.literal("scores").executes(ctx -> {
            ctx.getSource().sendSuccess(game::scoreLine, false);
            return 1;
        }));

        root.then(Commands.literal("reload").executes(ctx -> {
            if (!allowed(ctx)) return 0;
            game.reloadQuestions();
            ctx.getSource().sendSuccess(() -> msg("Loaded " + game.questionCount() + " questions from " + QuestionBank.path(), ChatFormatting.GREEN), false);
            return 1;
        }));

        root.then(Commands.literal("reset").executes(ctx -> {
            if (!allowed(ctx)) return 0;
            game.resetAll();
            board.refresh(game);
            ctx.getSource().sendSuccess(() -> msg("Game reset. Scores cleared.", ChatFormatting.YELLOW), true);
            return 1;
        }));

        root.then(Commands.literal("teamname")
                .then(Commands.argument("team", StringArgumentType.word()).suggests(TEAMS)
                        .then(Commands.argument("name", StringArgumentType.greedyString()).executes(ctx -> {
                            if (!allowed(ctx)) return 0;
                            int t = teamIndex(StringArgumentType.getString(ctx, "team"));
                            if (t < 0) {
                                ctx.getSource().sendFailure(msg("Team must be nova or nebula.", ChatFormatting.RED));
                                return 0;
                            }
                            game.setTeamLabel(t, StringArgumentType.getString(ctx, "name"));
                            board.refresh(game);
                            ctx.getSource().sendSuccess(game::scoreLine, true);
                            return 1;
                        }))));

        d.register(root);
    }

    private void showBoard(MinecraftServer s) {
        if (board.isBuilt()) board.refresh(game);
        else game.broadcastBoard(s);
    }

    private int startQuestion(CommandContext<CommandSourceStack> ctx, int index) {
        if (!allowed(ctx)) return 0;
        if (index >= game.questionCount()) {
            ctx.getSource().sendFailure(msg("Only " + game.questionCount() + " questions are loaded.", ChatFormatting.RED));
            return 0;
        }
        MinecraftServer s = ctx.getSource().getServer();
        game.startQuestion(index);
        game.ding(s);
        game.title(s, Game.t(Game.SHOW_NAME, Game.CYAN, true), Game.t(game.current().question, Game.STAR, false), 80);
        showBoard(s);
        return 1;
    }
}
