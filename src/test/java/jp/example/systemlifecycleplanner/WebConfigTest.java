package jp.example.systemlifecycleplanner;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.mock.web.MockHttpSession;

@SpringBootTest(properties = {"DEMO_USERNAME=demo-test", "DEMO_PASSWORD=demo-test-password"})
@AutoConfigureMockMvc
class WebConfigTest {
    @Autowired MockMvc mvc;

    @Test
    void publicPagesAreReadableAndAppRequiresLogin() throws Exception {
        mvc.perform(get("/login.html")).andExpect(status().isOk());
        mvc.perform(get("/disclaimer.html")).andExpect(status().isOk());
        mvc.perform(get("/license.html")).andExpect(status().isOk());
        mvc.perform(get("/api/systems")).andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login.html"));
        mvc.perform(get("/")).andExpect(status().is3xxRedirection());
    }

    @Test
    void loginAndLogoutProtectSession() throws Exception {
        mvc.perform(post("/login").with(csrf()).param("username", "demo-test")
                .param("password", "wrong")).andExpect(redirectedUrl("/login.html?error"));
        MvcResult login = mvc.perform(post("/login").with(csrf()).param("username", "demo-test")
                .param("password", "demo-test-password"))
                .andExpect(redirectedUrl("/"))
                .andReturn();
        var session = (MockHttpSession) login.getRequest().getSession(false);
        mvc.perform(get("/api/status").session(session)).andExpect(status().isOk());
        mvc.perform(post("/logout").session(session).with(csrf()))
                .andExpect(redirectedUrl("/login.html?logout"));
        mvc.perform(get("/api/status").session(session)).andExpect(status().is3xxRedirection());
    }
}
