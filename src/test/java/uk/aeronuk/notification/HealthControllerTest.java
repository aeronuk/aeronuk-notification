package uk.aeronuk.notification;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class HealthControllerTest extends AbstractIntegrationTest {

    @Test
    void healthReturnsOk() {
        var response = restTemplate.getForEntity("/health", String.class);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).contains("\"status\":\"ok\"");
    }
}
