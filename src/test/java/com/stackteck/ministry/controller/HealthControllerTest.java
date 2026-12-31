package com.stackteck.ministry.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.stackteck.ministry.GlobalExceptionHandler;
import com.stackteck.ministry.auth.JwtService;
import com.stackteck.ministry.auth.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(HealthController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import(GlobalExceptionHandler.class)
@TestPropertySource(properties = {
    "app.ministry-name=Helping Hands Ministry (HHM) - Kenya",
    "app.currency=KES",
    "app.cors.allowed-origin=http://localhost:5173"
})
class HealthControllerTest {

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private UserRepository userRepository;

    @Autowired 
    private MockMvc mockMvc;

    @Test
    void healthEndpointReturnsApiResponseEnvelope() throws Exception {
        mockMvc.perform(get("/api/health"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.message").value("Service is healthy"))
            .andExpect(jsonPath("$.time").isNotEmpty())
            .andExpect(jsonPath("$.body.status").value("UP"))
            .andExpect(jsonPath("$.body.currency").value("KES"))
            .andExpect(jsonPath("$.body.ministry").value("Helping Hands Ministry (HHM) - Kenya"));
    }
}
