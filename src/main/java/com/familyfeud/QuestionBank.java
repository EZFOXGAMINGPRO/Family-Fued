package com.familyfeud;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Loads survey questions from config/familyfeud/questions.json. */
public class QuestionBank {
    public static class Answer {
        public String text;
        public int points;
    }

    public static class Question {
        public String question;
        public List<Answer> answers = new ArrayList<>();
    }

    private static class FileData {
        List<Question> questions = new ArrayList<>();
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static Path path() {
        return FabricLoader.getInstance().getConfigDir().resolve("familyfeud").resolve("questions.json");
    }

    public static List<Question> load() {
        Path p = path();
        try {
            if (!Files.exists(p)) {
                Files.createDirectories(p.getParent());
                try (Writer w = Files.newBufferedWriter(p)) {
                    GSON.toJson(defaults(), w);
                }
            }
            try (Reader r = Files.newBufferedReader(p)) {
                FileData data = GSON.fromJson(r, FileData.class);
                if (data != null && data.questions != null && !data.questions.isEmpty()) {
                    return data.questions;
                }
            }
        } catch (Exception e) {
            FamilyFeudMod.LOGGER.error("Could not read {}: {}", p, e.toString());
        }
        return defaults().questions;
    }

    private static Question q(String text, Object... pairs) {
        Question q = new Question();
        q.question = text;
        for (int i = 0; i < pairs.length; i += 2) {
            Answer a = new Answer();
            a.text = (String) pairs[i];
            a.points = (Integer) pairs[i + 1];
            q.answers.add(a);
        }
        return q;
    }

    private static FileData defaults() {
        FileData d = new FileData();
        d.questions.add(q("Name something you find in a Minecraft village",
                "Villager", 38, "Iron Golem", 21, "Farm", 15, "Bed", 11, "Bell", 9, "Well", 6));
        d.questions.add(q("Name a mob you hear before you see it",
                "Creeper", 45, "Skeleton", 20, "Ghast", 14, "Enderman", 12, "Zombie", 9));
        d.questions.add(q("Name something you do right after spawning in a new world",
                "Punch a tree", 52, "Look around", 18, "Craft a table", 14, "Run from mobs", 10, "Build a shelter", 6));
        d.questions.add(q("Name a reason you would lose all your items",
                "Lava", 34, "Falling in the void", 25, "Creeper", 17, "Drowning", 12, "Cactus", 7, "Lag", 5));
        d.questions.add(q("Name something you would take to the Nether",
                "Pickaxe", 30, "Food", 22, "Flint and steel", 18, "Gold armor", 16, "Obsidian", 14));
        d.questions.add(q("Name a block you use to build a house",
                "Oak planks", 31, "Cobblestone", 27, "Glass", 16, "Stone bricks", 14, "Wool", 8, "Dirt", 4));
        return d;
    }
}
