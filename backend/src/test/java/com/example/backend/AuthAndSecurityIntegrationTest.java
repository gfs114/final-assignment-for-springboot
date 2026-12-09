package com.example.backend;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.hamcrest.Matchers.hasItem;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthAndSecurityIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void wrongPasswordReturns401AndValidLoginReturnsLoginVO() throws Exception {
        mockMvc.perform(post("/api/auth/check-username")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"  admin  \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.message").value("ok"))
                .andExpect(jsonPath("$.data.exists").value(true));

        mockMvc.perform(post("/api/auth/check-username")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"nonexistent_user_99999\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.exists").value(false));

        mockMvc.perform(post("/api/auth/check-username")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"   \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.exists").value(false));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"wrongpass\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));

        MvcResult adminRes = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"admin123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.username").value("admin"))
                .andExpect(jsonPath("$.data.role").value("ADMIN"))
                .andExpect(jsonPath("$.data.authorities", hasItem("ROLE_ADMIN")))
                .andReturn();

        JsonNode adminJson = objectMapper.readTree(adminRes.getResponse().getContentAsString());
        assertNotNull(adminJson.path("data").path("token").asString());
    }

    @Test
    void registerProfilePasswordChangeAndAuthorizationBoundaries() throws Exception {
        String tempUser = "it_user_" + System.currentTimeMillis();
        try {
            mockMvc.perform(post("/api/auth/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"username\":\"" + tempUser + "\",\"password\":\"pass1234\",\"nickname\":\"集成测试员\",\"email\":\"it@example.com\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.username").value(tempUser))
                    .andExpect(jsonPath("$.data.role").value("USER"));

            mockMvc.perform(post("/api/auth/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"username\":\"" + tempUser + "\",\"password\":\"pass1234\",\"nickname\":\"重复\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value(400));

            mockMvc.perform(get("/api/user/profile"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value(401));

            mockMvc.perform(get("/api/user/profile")
                            .header("Authorization", "Bearer invalid.jwt.token"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value(401));

            String userToken = loginAndGetToken(tempUser, "pass1234");

            MvcResult profileRes = mockMvc.perform(get("/api/user/profile")
                            .header("Authorization", "Bearer " + userToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.username").value(tempUser))
                    .andExpect(jsonPath("$.data.role").value("USER"))
                    .andReturn();
            assertFalse(profileRes.getResponse().getContentAsString().contains("password"));

            mockMvc.perform(get("/api/admin/dashboard")
                            .header("Authorization", "Bearer " + userToken))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(403));

            mockMvc.perform(delete("/api/admin/cache/flush")
                            .header("Authorization", "Bearer " + userToken))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(403));

            mockMvc.perform(put("/api/user/password")
                            .header("Authorization", "Bearer " + userToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"oldPassword\":\"wrongold\",\"newPassword\":\"newpass123\",\"confirmPassword\":\"newpass123\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value(400));

            mockMvc.perform(put("/api/user/password")
                            .header("Authorization", "Bearer " + userToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"oldPassword\":\"pass1234\",\"newPassword\":\"newpass123\",\"confirmPassword\":\"newpass123\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));

            mockMvc.perform(post("/api/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"username\":\"" + tempUser + "\",\"password\":\"pass1234\"}"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value(401));

            String newToken = loginAndGetToken(tempUser, "newpass123");
            assertNotNull(newToken);

            String adminToken = loginAndGetToken("admin", "admin123");
            Long adminId = jdbcTemplate.queryForObject("SELECT id FROM sys_user WHERE username = 'admin'", Long.class);

            mockMvc.perform(put("/api/admin/users/" + adminId + "/role")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"role\":\"USER\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value(400));

            mockMvc.perform(put("/api/admin/users/" + adminId + "/status")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"status\":0}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value(400));
        } finally {
            Long uid = jdbcTemplate.query("SELECT id FROM sys_user WHERE username = ?",
                    rs -> rs.next() ? rs.getLong(1) : null, tempUser);
            if (uid != null) {
                jdbcTemplate.update("DELETE FROM sys_user_role WHERE user_id = ?", uid);
                jdbcTemplate.update("DELETE FROM user_favorites WHERE user_id = ?", uid);
                jdbcTemplate.update("DELETE FROM sys_user WHERE id = ?", uid);
            }
        }
    }

    @Test
    void staticBrandLogoAndProductImageArePublic200() throws Exception {
        mockMvc.perform(get("/images/brands/apple.png"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/images/phones/apple-iphone-16.jpg"))
                .andExpect(status().isOk());
    }

    private String loginAndGetToken(String username, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString())
                .path("data").path("token").asString();
    }

}
