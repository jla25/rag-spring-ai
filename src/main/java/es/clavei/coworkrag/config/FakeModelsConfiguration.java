package es.clavei.coworkrag.config;

import es.clavei.coworkrag.adapters.fake.FakeChatModel;
import es.clavei.coworkrag.adapters.fake.FakeEmbeddingModel;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/** Modelos deterministas. Solo existen con el perfil {@code fake}. */
@Configuration
@Profile("fake")
public class FakeModelsConfiguration {

    @Bean
    public FakeChatModel fakeChatModel() {
        return new FakeChatModel();
    }

    @Bean
    public FakeEmbeddingModel fakeEmbeddingModel(RagProperties properties) {
        return new FakeEmbeddingModel(properties.embedding().dimension());
    }
}
