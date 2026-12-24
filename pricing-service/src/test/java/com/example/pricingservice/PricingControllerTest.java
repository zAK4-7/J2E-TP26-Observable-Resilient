package com.example.pricingservice;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class PricingControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void healthProbeIsUp() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void readinessProbeIsUp() throws Exception {
        mockMvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void priceIsStableForAGivenBook() throws Exception {
        // bookId 1 -> 50 + (1 % 10) * 5 = 55. The random failure only triggers 30% of the time,
        // so the assertion is done on a deterministic id with a bounded attempt.
        double expected = 55.0;
        boolean matched = false;
        for (int attempt = 0; attempt < 12 && !matched; attempt++) {
            try {
                String body = mockMvc.perform(get("/api/prices/1"))
                        .andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString();
                matched = Double.parseDouble(body) == expected;
            } catch (Exception ignored) {
                // a simulated random failure, retry
            }
        }
        org.junit.jupiter.api.Assertions.assertTrue(matched, "price for book 1 must be 55.0");
    }

    @Test
    void forcedFailureThrows() {
        // The controller lets the exception bubble: with no error mapping it
        // becomes a 500 for a real HTTP client, here MockMvc rethrows it.
        Exception ex = org.junit.jupiter.api.Assertions.assertThrows(Exception.class, () ->
                mockMvc.perform(get("/api/prices/1").param("fail", "true")));
        boolean causedByForcedFailure = false;
        Throwable cursor = ex;
        while (cursor != null) {
            if (cursor instanceof IllegalStateException
                    && cursor.getMessage() != null
                    && cursor.getMessage().contains("Pricing down (forced)")) {
                causedByForcedFailure = true;
                break;
            }
            cursor = cursor.getCause();
        }
        org.junit.jupiter.api.Assertions.assertTrue(causedByForcedFailure,
                "the forced failure must be reported");
    }
}