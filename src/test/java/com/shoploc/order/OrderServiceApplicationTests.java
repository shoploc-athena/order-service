package com.shoploc.order;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import com.shoploc.order.testcontainers.TestcontainersConfiguration;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class OrderServiceApplicationTests {

	@Test
	void contextLoads() {
		assertThat(true).isTrue();
	}
}
