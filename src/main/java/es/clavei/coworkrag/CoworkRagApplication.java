package es.clavei.coworkrag;

import es.clavei.coworkrag.config.RagEnvironmentCheck;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class CoworkRagApplication {

    public static void main(String[] args) {
        SpringApplication application = new SpringApplication(CoworkRagApplication.class);
        application.addListeners(new RagEnvironmentCheck());
        application.run(args);
    }
}

