package com.yxw1268.fyp.web.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.yxw1268.fyp.service.InviteCodes;
import com.yxw1268.fyp.service.OtpService;
import com.yxw1268.fyp.service.ResendMailClient;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class InviteCodesTest {

    private final OtpService otp = mock(OtpService.class);
    private final ResendMailClient mail = mock(ResendMailClient.class);

    @Test
    void withoutASettingAnybodyMayRegister() {
        InviteCodes open = new InviteCodes("");
        assertThat(open.required()).isFalse();
        assertThat(open.admits(null)).isTrue();
    }

    @Test
    void aCodeMayBeTypedLoosely() {
        InviteCodes codes = new InviteCodes("Lift-2027-Mango, second-code-9");
        assertThat(codes.required()).isTrue();
        assertThat(codes.admits("lift 2027 mango ")).isTrue();
        assertThat(codes.admits("SECONDCODE9")).isTrue();
        assertThat(codes.admits("Lift-2027")).isFalse();
        assertThat(codes.admits("")).isFalse();
        assertThat(codes.admits(null)).isFalse();
    }

    @Test
    void aSettingThatIsNoGoodLetsNobodyIn() {
        for (String bad : new String[] { "1234", ",", " - , " }) {
            InviteCodes codes = new InviteCodes(bad);
            assertThat(codes.required()).as(bad).isTrue();
            assertThat(codes.admits(bad)).as(bad).isFalse();
            assertThat(codes.admits("")).as(bad).isFalse();
        }
    }

    @Test
    void noCodeNoEmail() throws Exception {
        MockMvc mvc = server("lift-2027-mango");
        mvc.perform(get("/api/register/invite")).andExpect(status().isOk()).andExpect(jsonPath("$.required").value(true));
        for (String body : new String[] { "{\"email\":\"a@example.com\"}", "{\"email\":\"a@example.com\",\"invite\":\"wrong-code\"}" }) {
            mvc
                .perform(post("/api/register/send-otp").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("invite"));
        }
        verifyNoInteractions(otp, mail);
    }

    @Test
    void withTheCodeTheEmailGoesOut() throws Exception {
        when(otp.issueOtp("a@example.com", OtpService.Purpose.REGISTER)).thenReturn(Optional.of("123456"));
        server("lift-2027-mango")
            .perform(
                post("/api/register/send-otp")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"a@example.com\",\"invite\":\"Lift 2027 Mango\"}")
            )
            .andExpect(status().isOk());
        verify(mail).sendOtp(eq("a@example.com"), anyString(), anyString(), eq("123456"));
    }

    @Test
    void whileOpenTheAppDoesNotAskForOne() throws Exception {
        when(otp.issueOtp(anyString(), any())).thenReturn(Optional.of("123456"));
        MockMvc mvc = server("");
        mvc.perform(get("/api/register/invite")).andExpect(jsonPath("$.required").value(false));
        mvc
            .perform(post("/api/register/send-otp").contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"a@example.com\"}"))
            .andExpect(status().isOk());
    }

    private MockMvc server(String codes) {
        return MockMvcBuilders.standaloneSetup(new RegisterController(otp, mail, new InviteCodes(codes))).build();
    }
}
