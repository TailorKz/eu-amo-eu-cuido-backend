package com.ipora.api.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Valida o endpoint publico de versao sem autenticacao.
 *
 * Sobe o contexto com as mesmas propriedades de teste dos demais testes do
 * projeto (banco H2 em memoria + placeholders de S3/Twilio/token), pois o
 * contexto completo exige esses valores para subir.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:versao;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
        "aws.accessKeyId=teste",
        "aws.secretAccessKey=teste",
        "aws.region=us-east-1",
        "aws.s3.bucket=teste",
        "twilio.account.sid=teste",
        "twilio.auth.token=teste",
        "twilio.phone.number=+5500000000000",
        "twilio.whatsapp.number=whatsapp:+550000000000",
        "twilio.whatsapp.content.sid=HX00000000000000000000000000000000",
        "api.security.token.secret=segredo-de-teste-com-48-caracteres-para-o-token"
})
class VersaoAppControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void retornaVersaoAtualEUrlsDasLojasSemAutenticacao() throws Exception {
        mockMvc.perform(get("/api/versao"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.versaoAtual").value("1.0.6"))
                .andExpect(jsonPath("$.versaoMinima").value("1.0.5"))
                .andExpect(jsonPath("$.urlAndroid")
                        .value("https://play.google.com/store/apps/details?id=com.tailorkz.euamoeucuido"))
                .andExpect(jsonPath("$.urlIos")
                        .value("https://apps.apple.com/br/app/eu-amo-eu-cuido/id6762488953"));
    }
}
