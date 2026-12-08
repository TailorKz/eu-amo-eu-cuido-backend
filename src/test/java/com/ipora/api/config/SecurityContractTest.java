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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Contrato de seguranca das rotas protegidas do painel.
 *
 * <p>Proposito: o painel depende de receber 401 (JSON) quando a sessao expira e
 * de 403 (com corpo) quando o usuario autenticado realmente nao tem permissao.
 * Em producao o backend antigo respondia 403 com corpo vazio para request sem
 * sessao, quebrando o contrato. Estes testes travam o comportamento correto:
 *
 * <ul>
 *   <li>GET protegido sem cookie/header = 401 JSON (nao 403 vazio);</li>
 *   <li>durante manutencao, request protegida anonima = 503 (nao 401 nem 403);</li>
 *   <li>403 real de autorizacao (usuario autenticado sem perfil) continua 403
 *       e nunca e convertido em 401.</li>
 * </ul>
 *
 * Sobe o contexto completo com H2 em memoria e os mesmos placeholders dos demais
 * testes do projeto (S3/Twilio/token).
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:seguranca;DB_CLOSE_DELAY=-1",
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
class SecurityContractTest {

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
    }

    @Test
    void getSetoresSemAutenticacaoDevolve401Json() throws Exception {
        mockMvc.perform(get("/api/setores").param("cidade", "Iporã do Oeste"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.mensagem").value("Token não encontrado."));
    }

    @Test
    void emManutencaoSetoresAnonimoDevolve503Nao401() throws Exception {
        ConfiguracaoGlobal config = new ConfiguracaoGlobal();
        config.setEmManutencao(true);
        configuracaoGlobalRepository.save(config);

        mockMvc.perform(get("/api/setores").param("cidade", "Iporã do Oeste"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.mensagem")
                        .value("O sistema está temporariamente em manutenção."));
    }

    @Test
    void cidadaoAutenticadoEmRotaDeEquipeRecebe403Nao401() throws Exception {
        Cidadao cidadao = new Cidadao();
        cidadao.setNome("Cidadão Comum");
        cidadao.setTelefone("69999999997");
        cidadao.setSenha(passwordEncoder.encode("senha123"));
        cidadao.setPerfil("CIDADAO");
        cidadao.setCidade("Iporã do Oeste");
        cidadao = cidadaoRepository.save(cidadao);

        String token = tokenService.gerarToken(cidadao);

        // /api/solicitacoes/cidade/{cidade} exige Perfis.EQUIPE. Um cidadao
        // autenticado sem esse perfil deve receber 403 (autorizacao), nunca 401.
        mockMvc.perform(get("/api/solicitacoes/cidade/Qualquer")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }
}
