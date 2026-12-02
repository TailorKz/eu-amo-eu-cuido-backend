package com.ipora.api.config;

import com.ipora.api.domain.Cidadao;
import com.ipora.api.domain.ConfiguracaoGlobal;
import com.ipora.api.repository.CidadaoRepository;
import com.ipora.api.repository.ConfiguracaoGlobalRepository;
import com.ipora.api.service.TokenService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Valida o ManutencaoFilter: quando o sistema esta em manutencao, so passam o
 * endpoint publico de manutencao, o login e o SUPER_ADMIN; o restante recebe 503.
 *
 * Sobe o contexto completo com H2 em memoria e os mesmos placeholders dos demais
 * testes do projeto (S3/Twilio/token).
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:manutencao;DB_CLOSE_DELAY=-1",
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
class ManutencaoFilterTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ConfiguracaoGlobalRepository configuracaoGlobalRepository;

    @Autowired
    private CidadaoRepository cidadaoRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private TokenService tokenService;

    @BeforeEach
    void setUp() {
        configuracaoGlobalRepository.deleteAll();
        cidadaoRepository.deleteAll();

        ConfiguracaoGlobal config = new ConfiguracaoGlobal();
        config.setEmManutencao(true);
        configuracaoGlobalRepository.save(config);
    }

    @Test
    void emManutencaoEndpointDeManutencaoPermaneceAcessivel() throws Exception {
        mockMvc.perform(get("/api/configuracao-global/manutencao"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.emManutencao").value(true));
    }

    @Test
    void emManutencaoLoginPermaneceAcessivel() throws Exception {
        // Credenciais invalidas: se o filtro tivesse bloqueado, o codigo seria 503.
        // 401 prova que a requisicao passou pelo ManutencaoFilter e chegou ao controller.
        mockMvc.perform(post("/api/cidadaos/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"telefone\":\"69999999999\",\"cidade\":\"Qualquer\",\"senha\":\"senha-errada\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void emManutencaoRequisicaoComumSemAutenticacaoRecebe503() throws Exception {
        mockMvc.perform(get("/api/cidadaos/cidade/Qualquer"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.mensagem").value("O sistema está temporariamente em manutenção."));
    }

    @Test
    void emManutencaoSuperAdminPermaneceAcessivel() throws Exception {
        Cidadao admin = new Cidadao();
        admin.setNome("Super Admin");
        admin.setTelefone("69999999998");
        admin.setSenha(passwordEncoder.encode("senha123"));
        admin.setPerfil("SUPER_ADMIN");
        admin.setCidade("Ipora do Oeste");
        admin = cidadaoRepository.save(admin);

        String token = tokenService.gerarToken(admin);

        // Endpoint restrito a SUPER_ADMIN (nao esta na lista de liberados pela
        // manutencao). Se o filtro respeitar o perfil, retorna 200 e nao 503.
        mockMvc.perform(get("/api/configuracao-global")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }
}
