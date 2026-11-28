package es.clavei.coworkrag.adapters.prompts;

import es.clavei.coworkrag.domain.error.ConfigurationException;
import es.clavei.coworkrag.domain.port.PromptRepository;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

/** Plantillas en {@code <prompts-path>/<nombre>_<versión>.md}. */
public final class FilePromptRepository implements PromptRepository {

    private static final Pattern NAME = Pattern.compile("^[a-z][a-z0-9_]*$");
    private static final Pattern VERSION = Pattern.compile("^v\\d+$");

    private final Path basePath;

    public FilePromptRepository(Path basePath) {
        this.basePath = basePath;
    }

    @Override
    public String get(String name, String version) {
        if (name == null || version == null || !NAME.matcher(name).matches() || !VERSION.matcher(version).matches()) {
            throw new ConfigurationException("Invalid prompt name or version: '" + name + "' '" + version + "'");
        }
        Path path = this.basePath.resolve(name + "_" + version + ".md");
        if (!Files.isRegularFile(path)) {
            throw new ConfigurationException("Prompt not found: " + path);
        }
        try {
            return Files.readString(path, StandardCharsets.UTF_8);
        }
        catch (IOException exception) {
            throw new ConfigurationException("Prompt not found: " + path, exception);
        }
    }
}
