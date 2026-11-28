import com.sun.net.httpserver.HttpServer;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class SendicoSniper {

    private static final String TG_BOT_TOKEN = "9206011248:AAEMcGmrM4T3Hn10Uu2UBz0Kx78sFIw2uzw";
    private static final String TG_CHAT_ID = "6528358617";

    private static final List<String> BRANDS = List.of(
            "ナンバーナイン",
            "ラフシモンズ",
            "ゴーシャ"
    );

    private static final Set<String> seenItems = new HashSet<>();
    private static boolean isFirstRun = true;

    public static void main(String[] args) throws Exception {
        // Запускаем мини-сервер, чтобы Render видел порт и не выключал бота
        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "10000"));
        HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
        server.createContext("/", exchange -> {
            String response = "Bot is running!";
            exchange.sendResponseHeaders(200, response.length());
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(response.getBytes());
            }
        });
        server.start();

        System.out.println("Запуск мониторинга Sendico...");
        sendTelegramAlert("🤖 Парсер запущен 24/7! Слежу за Number (N)ine, Raf Simons и Gosha.");

        while (true) {
            try {
                for (String brand : BRANDS) {
                    String encodedBrand = URLEncoder.encode(brand, StandardCharsets.UTF_8);
                    String fullUrl = "https://" + "://sendico.com" + encodedBrand + "&sort=created_desc";
                    checkNewItems(fullUrl);
                    Thread.sleep(5_000);
                }

                if (isFirstRun) {
                    isFirstRun = false;
                    System.out.println("Первичная база собрана. Отслеживается лотов: " + seenItems.size());
                }

                Thread.sleep(60_000);
            } catch (Exception e) {
                System.err.println("Ошибка: " + e.getMessage());
                try {
                    Thread.sleep(30_000);
                } catch (InterruptedException ignored) {}
            }
        }
    }

    private static void checkNewItems(String url) throws Exception {
        Document doc = Jsoup.connect(url)
                .userAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
                .header("Accept-Language", "ru-RU,ru;q=0.9,en-US;q=0.8,en;q=0.7")
                .timeout(15_000)
                .get();

        Elements items = doc.select("a[href*='/shop/'][href*='/catalog/']");

        for (Element item : items) {
            String link = item.absUrl("href");

            if (!link.isEmpty() && seenItems.add(link)) {
                if (!isFirstRun) {
                    String title = item.text().isEmpty() ? "Новый лот" : item.text();
                    String message = "🔥 Найдена новая вещь!\n" + title + "\n" + link;
                    System.out.println(message);
                    sendTelegramAlert(message);
                }
            }
        }
    }

    private static void sendTelegramAlert(String text) {
        try {
            String encodedText = URLEncoder.encode(text, StandardCharsets.UTF_8);
            String apiBase = "https://" + "api.telegram.org/bot";
            String urlString = apiBase + TG_BOT_TOKEN + "/sendMessage?chat_id=" + TG_CHAT_ID + "&text=" + encodedText;
            URL url = new URL(urlString);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.getResponseCode();
        } catch (Exception e) {
            System.err.println("Ошибка отправки в ТГ: " + e.getMessage());
        }
    }
}
