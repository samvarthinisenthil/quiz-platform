package com.quiz.live;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.http.MediaType;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.hamcrest.Matchers.containsString;

@SpringBootTest
@AutoConfigureMockMvc
class LiveQuizHttpTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;

    @Test void roomApiAndFrontendWorkTogether() throws Exception {
        mvc.perform(get("/")).andExpect(status().isOk());
        mvc.perform(get("/index.html")).andExpect(status().isOk()).andExpect(content().string(containsString("QuizRush")));
        mvc.perform(get("/quiz.js")).andExpect(status().isOk());
        mvc.perform(get("/users")).andExpect(status().isNotFound());
        JsonNode host=mapper.readTree(mvc.perform(post("/api/live/rooms").contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Demo\",\"questions\":[{\"prompt\":\"Question?\",\"options\":[\"a\",\"b\",\"c\",\"d\"],\"correctIndex\":1,\"seconds\":60}]}"))
                .andExpect(status().isCreated()).andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsString());
        String path="/api/live/rooms/"+host.get("code").asText(), hostToken=host.get("token").asText();
        JsonNode player=mapper.readTree(mvc.perform(post(path+"/join").contentType(MediaType.APPLICATION_JSON).content("{\"nickname\":\"Player\"}"))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        String pToken=player.get("token").asText();
        mvc.perform(get(path).header("X-Quiz-Token","not-a-member")).andExpect(status().isForbidden());
        mvc.perform(post(path+"/advance").header("X-Quiz-Token",pToken).contentType(MediaType.APPLICATION_JSON).content("{\"round\":-1,\"phase\":\"LOBBY\"}"))
            .andExpect(status().isForbidden());
        mvc.perform(post(path+"/advance").header("X-Quiz-Token",hostToken).contentType(MediaType.APPLICATION_JSON).content("{\"round\":-1,\"phase\":\"LOBBY\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.phase").value("QUESTION"));
        mvc.perform(get(path).header("X-Quiz-Token",pToken)).andExpect(status().isOk()).andExpect(jsonPath("$.correctIndex").doesNotExist())
            .andExpect(jsonPath("$.yourScore").doesNotExist());
        mvc.perform(post(path+"/answer").header("X-Quiz-Token",pToken).contentType(MediaType.APPLICATION_JSON).content("{\"round\":0,\"option\":1}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.phase").value("REVEAL")).andExpect(jsonPath("$.correctIndex").value(1));
        mvc.perform(post(path+"/advance").header("X-Quiz-Token",hostToken).contentType(MediaType.APPLICATION_JSON).content("{\"round\":0,\"phase\":\"REVEAL\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.phase").value("FINISHED"));
    }
}
