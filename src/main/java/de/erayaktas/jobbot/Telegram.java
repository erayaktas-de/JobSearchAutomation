package de.erayaktas.jobbot;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Small client for the Telegram Bot API (https://core.telegram.org/bots/api).
 * Talks only to one chat: the one in TELEGRAM_CHAT_ID.
 *
 * The methods are not final, so tests can replace them with a fake that records the calls
 * instead of sending anything.
 */
public class Telegram {

    /** A button under a message. Pressing it sends {@code data} back to the bot (max. 64 bytes). */
    public record Button(String text, String data) {
    }

    static final ObjectMapper JSON = new ObjectMapper();
    private static final HttpClient HTTP = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

    private final String token;
    private final String chatId;

    public Telegram(String token, String chatId) {
        this.token = token;
        this.chatId = chatId;
    }

    public String chatId() {
        return chatId;
    }

    /** Sends a text message, optionally with buttons in one row. Returns its message_id, or -1 on error. */
    public long sendMessage(String text, List<Button> buttons) {
        ObjectNode body = JSON.createObjectNode();
        body.put("chat_id", chatId);
        body.put("text", text);
        body.putObject("link_preview_options").put("is_disabled", true);
        if (buttons != null && !buttons.isEmpty()) {
            ArrayNode row = body.putObject("reply_markup").putArray("inline_keyboard").addArray();
            for (Button b : buttons) {
                row.addObject().put("text", b.text()).put("callback_data", b.data());
            }
        }
        JsonNode result = call("sendMessage", body);
        return result == null ? -1 : result.path("message_id").asLong(-1);
    }

    /** Replaces the text of a message we sent earlier. Its buttons disappear. */
    public void editMessage(long messageId, String text) {
        ObjectNode body = JSON.createObjectNode();
        body.put("chat_id", chatId);
        body.put("message_id", messageId);
        body.put("text", text);
        body.putObject("link_preview_options").put("is_disabled", true);
        call("editMessageText", body);
    }

    /** Tells Telegram that a button press was handled (stops the loading spinner on the button). */
    public void answerCallback(String callbackQueryId, String text) {
        ObjectNode body = JSON.createObjectNode();
        body.put("callback_query_id", callbackQueryId);
        if (text != null) body.put("text", text);
        call("answerCallbackQuery", body);
    }

    /**
     * Returns the updates (button presses, messages) that arrived since {@code offset}.
     * Telegram keeps them for 24 hours, so a bot that runs once an hour misses nothing.
     */
    public List<JsonNode> getUpdates(long offset) {
        ObjectNode body = JSON.createObjectNode();
        body.put("offset", offset);
        body.put("timeout", 0);
        body.putArray("allowed_updates").add("message").add("callback_query");
        JsonNode result = call("getUpdates", body);
        List<JsonNode> updates = new ArrayList<>();
        if (result != null && result.isArray()) result.forEach(updates::add);
        return updates;
    }

    /** Sends a file, e.g. the PDF of a cover letter. */
    public void sendDocument(String fileName, byte[] content, String caption) {
        String boundary = "----jobbot" + UUID.randomUUID();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeField(out, boundary, "chat_id", chatId);
        if (caption != null) writeField(out, boundary, "caption", caption);
        write(out, "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"document\"; filename=\"" + fileName + "\"\r\n"
                + "Content-Type: application/pdf\r\n\r\n");
        out.writeBytes(content);
        write(out, "\r\n--" + boundary + "--\r\n");

        HttpRequest request = HttpRequest.newBuilder(URI.create(url("sendDocument")))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(out.toByteArray()))
                .build();
        send(request, "sendDocument");
    }

    private static void writeField(ByteArrayOutputStream out, String boundary, String name, String value) {
        write(out, "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"" + name + "\"\r\n\r\n"
                + value + "\r\n");
    }

    private static void write(ByteArrayOutputStream out, String text) {
        out.writeBytes(text.getBytes(StandardCharsets.UTF_8));
    }

    private String url(String method) {
        return "https://api.telegram.org/bot" + token + "/" + method;
    }

    /** Calls a Bot API method with a JSON body and returns the "result" part, or null on error. */
    private JsonNode call(String method, ObjectNode body) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url(method)))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8))
                .build();
        return send(request, method);
    }

    private JsonNode send(HttpRequest request, String method) {
        try {
            HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            JsonNode json = JSON.readTree(response.body());
            if (!json.path("ok").asBoolean()) {
                // the token is in the URL, so only the description is logged
                System.err.println("Telegram " + method + " failed: " + json.path("description").asText(response.body()));
                return null;
            }
            return json.path("result");
        } catch (Exception e) {
            System.err.println("Telegram " + method + " failed: " + e.getMessage());
            return null;
        }
    }
}
