package comp;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.MinecraftServer;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Необязательный ИИ: переводит свободную фразу в одну из задач. */
public final class Llm {
    private static String url = "https://api.openai.com/v1/chat/completions";
    private static String key = "";
    private static String model = "";

    static void load() {
        Path file = FabricLoader.getInstance().getConfigDir().resolve("companions.json");
        try {
            if (!Files.exists(file)) {
                Files.writeString(file, new Gson().toJson(Map.of("apiUrl", url, "apiKey", "", "model", "")));
                return;
            }
            JsonObject o = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            url = o.get("apiUrl").getAsString();
            key = o.get("apiKey").getAsString();
            model = o.get("model").getAsString();
        } catch (Exception e) {
            System.err.println("[companions] Ошибка настроек: " + e.getMessage());
        }
    }

    static void ask(MinecraftServer server, String text, Consumer<Task> ok, Runnable fail) {
        if (key.isBlank() || model.isBlank()) {
            fail.run();
            return;
        }
        try {
            String system = "Ты компаньон в Minecraft. Выбери задачу для фразы игрока и ответь только одним словом: "
                    + "FOLLOW, STAY, GUARD, WOOD, MINE, FOOD, FARM или NONE.";
            String body = new Gson().toJson(Map.of("model", model, "messages", List.of(
                    Map.of("role", "system", "content", system),
                    Map.of("role", "user", "content", text))));
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(20))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + key)
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            HttpClient.newHttpClient().sendAsync(request, HttpResponse.BodyHandlers.ofString())
                    .whenComplete((response, error) -> server.execute(() -> {
                        try {
                            String answer = JsonParser.parseString(response.body()).getAsJsonObject()
                                    .getAsJsonArray("choices").get(0).getAsJsonObject()
                                    .getAsJsonObject("message").get("content").getAsString();
                            ok.accept(Task.valueOf(answer.trim().toUpperCase()));
                        } catch (Exception e) {
                            fail.run();
                        }
                    }));
        } catch (Exception e) {
            fail.run();
        }
    }
}
