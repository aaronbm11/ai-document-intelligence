package com.docintel;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.boot.testcontainers.context.ImportTestcontainers;

@ImportTestcontainers(PostgresTestcontainer.class)
@SpringBootTest
class BackendApplicationTests {

	@Autowired
	ApplicationContext context;

	@Test
	void contextLoads() {
	}

	// Spec: model-evaluation / Requirement: Contexto aislado de la demo / Scenario: La demo no carga la evaluación
	@Test
	void laDemoNoCargaLaEvaluacion() {
		assertThat(Arrays.stream(context.getBeanDefinitionNames())
				.map(name -> context.getType(name))
				.filter(type -> type != null && type.getName().startsWith("com.docintel.evaluation")))
				.isEmpty();
	}

}
