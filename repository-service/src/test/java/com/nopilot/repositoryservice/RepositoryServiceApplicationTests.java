package com.nopilot.repositoryservice;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;

// Starts the whole application: needs PostgreSQL and the JWT_SECRET / DB_PASSWORD (and for ai-service GROQ_API_KEY)
// environment variables. Opt in with NOPILOT_INTEGRATION_TESTS=true so a plain `mvn test` runs without infrastructure.
@EnabledIfEnvironmentVariable(named = "NOPILOT_INTEGRATION_TESTS", matches = "true")
@SpringBootTest
class RepositoryServiceApplicationTests {

	@Test
	void contextLoads() {
	}

}
