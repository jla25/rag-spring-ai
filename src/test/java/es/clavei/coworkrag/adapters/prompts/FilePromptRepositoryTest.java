package es.clavei.coworkrag.adapters.prompts;

import es.clavei.coworkrag.domain.error.ConfigurationException;
import es.clavei.coworkrag.domain.port.PromptRepository;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FilePromptRepositoryTest {

    @TempDir
    Path prompts;

    @Test
    void repositoryReadsNameAndVersion() throws Exception {
        Files.writeString(this.prompts.resolve("answer_v1.md"), "Hola {{question}}");
        FilePromptRepository repository = new FilePromptRepository(this.prompts);
        assertThat(repository).isInstanceOf(PromptRepository.class);
        assertThat(repository.get("answer", "v1")).isEqualTo("Hola {{question}}");
    }

    @Test
    void missingPromptFailsClearly() {
        assertThatThrownBy(() -> new FilePromptRepository(this.prompts).get("answer", "v9"))
                .isInstanceOf(ConfigurationException.class)
                .hasMessageContaining("Prompt not found");
    }

    @ParameterizedTest
    @CsvSource({"../secret,v1", "answer,1", "answer,v1.md"})
    void rejectsUnsafeNames(String name, String version) {
        assertThatThrownBy(() -> new FilePromptRepository(this.prompts).get(name, version))
                .isInstanceOf(ConfigurationException.class)
                .hasMessageContaining("Invalid prompt name or version");
    }
}
