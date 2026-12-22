package com.guild.app.discord;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.models.messages.Base64ImageSource;
import com.anthropic.models.messages.ContentBlockParam;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.StopReason;
import com.anthropic.models.messages.StructuredMessage;
import com.anthropic.models.messages.StructuredOutputConfig;
import com.anthropic.core.JsonSchemaLocalValidation;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Base64;
import java.util.List;

/**
 * Lê a tabela "Characters" do site da Cerberus numa print (Claude com visão + saída estruturada).
 * Há dois layouts: "Char lock state" ("Web sell locked to Dec 24, 2026") e "State of prohibition of sale"
 * ("The sale is blocked until December 21, 2026.").
 */
@Slf4j
@Component
public class SellBlockScreenshotReader {

    public record Reading(
            @JsonPropertyDescription("true only if the image shows the Characters table of the game website")
            boolean characterTable,
            @JsonPropertyDescription("one entry per character row in the table, top to bottom")
            List<Row> rows) {}

    public record Row(
            @JsonPropertyDescription("the Name column, exactly as written (case and letters preserved)")
            String character,
            @JsonPropertyDescription("the Guild column, exactly as written; empty string if blank")
            String guild,
            @JsonPropertyDescription("date from the lock/prohibition-of-sale column as YYYY-MM-DD; empty string if the row shows no sale lock")
            String lockedUntil) {}

    private static final String SYSTEM = """
            You read screenshots of the RF Online Cerberus website, "Characters" tab of a user profile.
            The table has the columns Name, Race, Level, Guild, Created, Contribution/Status points, PvP Points,
            kills, deaths and a last column about the sale lock. That last column comes in two layouts:
            - "Char lock state": e.g. "Web sell locked to Dec 24, 2026" -> 2026-12-24
            - "State of prohibition of sale": e.g. "The sale is blocked until December 21, 2026." -> 2026-12-21
            Transcribe names exactly, letter by letter: game names mix upper and lower case (e.g. "BlackLisT",
            "zChubby") and may use a capital I where an l would be expected (e.g. "BIackLisT"). Never add,
            drop or repeat a letter to make a name look more like a real word. If the image is not this table,
            set characterTable to false and return no rows.""";

    private final AnthropicClient client;
    private final String model;

    public SellBlockScreenshotReader(@Value("${guild.anthropic.api-key:}") String apiKey,
                                     @Value("${guild.anthropic.model:claude-haiku-5-5}") String model) {
        this.client = apiKey == null || apiKey.isBlank() ? null : AnthropicOkHttpClient.builder().apiKey(apiKey).build();
        this.model = model;
    }

    public boolean isEnabled() {
        return client != null;
    }

    @PreDestroy
    void close() {
        if (client != null) client.close();
    }

    /** Lê a print; lança exceção se a API falhar ou recusar. */
    public Reading read(byte[] image) {
        var params = MessageCreateParams.builder()
                .model(model)
                .maxTokens(4000L)
                .system(SYSTEM)
                .addUserMessageOfContentBlockParams(List.of(
                        ContentBlockParam.ofImage(Base64ImageSource.builder()
                                .mediaType(mediaType(image))
                                .data(Base64.getEncoder().encodeToString(image))
                                .build()),
                        ContentBlockParam.ofText("Read the character table in this screenshot.")))
                // Transcrever uma tabela não pede raciocínio: esforço baixo é mais rápido e barato.
                .outputConfig(StructuredOutputConfig.<Reading>builder()
                        .effort(OutputConfig.Effort.LOW)
                        .format(Reading.class, JsonSchemaLocalValidation.YES)
                        .build())
                .build();
        StructuredMessage<Reading> response = client.messages().create(params);
        if (response.stopReason().filter(StopReason.REFUSAL::equals).isPresent()) {
            throw new IllegalStateException("A leitura da print foi recusada.");
        }
        return response.content().stream()
                .flatMap(block -> block.text().stream())
                .map(text -> text.text())
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("A leitura da print veio vazia."));
    }

    /** Pelo conteúdo: a prévia redimensionada do Discord pode vir num formato diferente do original. */
    static Base64ImageSource.MediaType mediaType(byte[] b) {
        if (b.length > 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8) return Base64ImageSource.MediaType.IMAGE_JPEG;
        if (b.length > 3 && b[0] == 'G' && b[1] == 'I' && b[2] == 'F') return Base64ImageSource.MediaType.IMAGE_GIF;
        if (b.length > 11 && b[0] == 'R' && b[1] == 'I' && b[8] == 'W' && b[9] == 'E') return Base64ImageSource.MediaType.IMAGE_WEBP;
        return Base64ImageSource.MediaType.IMAGE_PNG;
    }
}
