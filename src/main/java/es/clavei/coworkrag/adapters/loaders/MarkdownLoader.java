package es.clavei.coworkrag.adapters.loaders;

import es.clavei.coworkrag.domain.error.DocumentLoadException;
import es.clavei.coworkrag.domain.model.Document;
import es.clavei.coworkrag.domain.port.DocumentLoader;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Locale;

/** Lee ficheros Markdown en UTF-8. */
public final class MarkdownLoader implements DocumentLoader {

    private final LocalDate today;

    public MarkdownLoader(LocalDate today) {
        this.today = today;
    }

    @Override
    public boolean supports(Path path) {
        Path fileName = path.getFileName();
        if (fileName == null) {
            return false;
        }
        String name = fileName.toString();
        int dot = name.lastIndexOf('.');
        if (dot < 0) {
            return false;
        }
        return name.substring(dot).toLowerCase(Locale.ROOT).equals(".md");
    }

    @Override
    public Document load(Path path) {
        String name = path.getFileName().toString();
        try {
            byte[] raw = Files.readAllBytes(path);
            CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT);
            String text = decoder.decode(ByteBuffer.wrap(raw)).toString();
            LocalDate effectiveToday = this.today != null ? this.today : LocalDate.now();
            return DocumentAssembly.build(path, raw, text, effectiveToday);
        } catch (IOException ex) {
            throw new DocumentLoadException(name + ": " + cause(ex), ex);
        }
    }

    private static String cause(IOException ex) {
        if (ex instanceof CharacterCodingException && ex.getMessage() != null) {
            return ex.getMessage();
        }
        if (ex.getMessage() != null) {
            return ex.getMessage();
        }
        return ex.toString();
    }
}
