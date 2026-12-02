package com.ipora.api.repository;

import com.ipora.api.domain.Cidadao;
import com.ipora.api.domain.Solicitacao;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Valida as queries dos relatorios contra um banco em memoria.
 *
 * Estas queries usam parametros com string vazia no lugar de null, e o
 * jeito de escrever isso errado so aparece quando o Hibernate monta o
 * repositorio, ou seja, no boot da aplicacao. Este teste pega o erro aqui.
 */
@SpringBootTest
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:relatorios;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        // A aplicacao fixa o dialeto Postgres, que manda "set client_min_messages"
        // ao criar o schema e o H2 nao entende. A JPQL que estamos testando e
        // independente de dialeto, entao o H2 serve so para subir o contexto.
        "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
        // O contexto sobe o S3Config e o Twilio, que exigem placeholder de env.
        // No teste nao ha credencial nenhuma e nenhum codigo chama esses servicos.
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
@Transactional
class RelatorioRepositoryTest {

    @Autowired
    private SolicitacaoRepository repository;

    @Autowired
    private CidadaoRepository cidadaoRepository;

    private Cidadao cidadao(String nome, String cidade) {
        Cidadao c = new Cidadao();
        c.setNome(nome);
        c.setCidade(cidade);
        c.setTelefone("69999999999");
        return cidadaoRepository.save(c);
    }

    private Solicitacao solicitacao(Cidadao dono, String categoria, String status, LocalDateTime quando) {
        Solicitacao s = new Solicitacao();
        s.setCidadao(dono);
        s.setCategoria(categoria);
        s.setStatus(status);
        s.setDataCriacao(quando);
        s.setLocalizacao("Rua de teste");
        return repository.save(s);
    }

    @Test
    void listaComSetorVazioNaoFiltraPorCategoria() {
        Cidadao ipora = cidadao("Maria", "Iporã do Oeste");
        solicitacao(ipora, "Iluminação", "PENDENTE", LocalDateTime.of(2026, 3, 10, 9, 0));
        solicitacao(ipora, "Saneamento", "RESOLVIDO", LocalDateTime.of(2026, 3, 12, 9, 0));

        List<Solicitacao> todas = repository.relatorioLista(
                "Iporã do Oeste", "", "",
                LocalDateTime.of(2026, 3, 1, 0, 0),
                LocalDateTime.of(2026, 3, 31, 23, 59),
                PageRequest.of(0, 500));

        assertEquals(2, todas.size());
    }

    @Test
    void listaFiltraPorSetorEStatus() {
        Cidadao ipora = cidadao("Joao", "Ipora do Oeste");
        solicitacao(ipora, "Iluminação", "PENDENTE", LocalDateTime.of(2026, 3, 10, 9, 0));
        solicitacao(ipora, "Saneamento", "RESOLVIDO", LocalDateTime.of(2026, 3, 12, 9, 0));

        List<Solicitacao> filtradas = repository.relatorioLista(
                "Ipora do Oeste", "Iluminação", "PENDENTE",
                LocalDateTime.of(2026, 3, 1, 0, 0),
                LocalDateTime.of(2026, 3, 31, 23, 59),
                PageRequest.of(0, 500));

        assertEquals(1, filtradas.size());
        assertEquals("Iluminação", filtradas.get(0).getCategoria());
    }

    @Test
    void listaNaoVazaCidadeDoVizininho() {
        solicitacao(cidadao("Ana", "Cidade A"), "Iluminação", "PENDENTE", LocalDateTime.of(2026, 3, 10, 9, 0));
        solicitacao(cidadao("Bia", "Cidade B"), "Iluminação", "PENDENTE", LocalDateTime.of(2026, 3, 10, 9, 0));

        List<Solicitacao> daCidadeA = repository.relatorioLista(
                "Cidade A", "", "",
                LocalDateTime.of(2026, 3, 1, 0, 0),
                LocalDateTime.of(2026, 3, 31, 23, 59),
                PageRequest.of(0, 500));

        assertEquals(1, daCidadeA.size());
        assertEquals("Cidade A", daCidadeA.get(0).getCidadao().getCidade());
    }

    @Test
    void contagensBatemComOLista() {
        Cidadao ipora = cidadao("Carlos", "Iporã do Oeste");
        solicitacao(ipora, "Iluminação", "PENDENTE", LocalDateTime.of(2026, 3, 10, 9, 0));
        solicitacao(ipora, "Iluminação", "EM_ANDAMENTO", LocalDateTime.of(2026, 3, 11, 9, 0));
        solicitacao(ipora, "Saúde", "RESOLVIDO", LocalDateTime.of(2026, 3, 12, 9, 0));
        solicitacao(ipora, "Saúde", "PENDENTE", LocalDateTime.of(2025, 1, 5, 9, 0));

        LocalDateTime de = LocalDateTime.of(2026, 3, 1, 0, 0);
        LocalDateTime ate = LocalDateTime.of(2026, 3, 31, 23, 59);

        assertEquals(3, repository.relatorioContagemPeriodo("Iporã do Oeste", "", de, ate));
        assertEquals(1, repository.relatorioContagemPorStatus("Iporã do Oeste", "", "PENDENTE", de, ate));
        assertEquals(1, repository.relatorioContagemPorStatus("Iporã do Oeste", "", "EM_ANDAMENTO", de, ate));
        assertEquals(1, repository.relatorioContagemPorStatus("Iporã do Oeste", "", "RESOLVIDO", de, ate));
        // Contagem por setor: o gestor fica preso ao proprio, entao sem filtro
        // traz as tres do periodo, e um setor especifico traz so as dele.
        assertEquals(2, repository.relatorioContagemPeriodo("Iporã do Oeste", "Iluminação", de, ate));
        assertEquals(1, repository.relatorioContagemPeriodo("Iporã do Oeste", "Saúde", de, ate));
    }

    @Test
    void limiteDaPaginaEhAplicadoNoBanco() {
        Cidadao ipora = cidadao("Dani", "Iporã do Oeste");
        for (int i = 0; i < 5; i++) {
            solicitacao(ipora, "Iluminação", "PENDENTE", LocalDateTime.of(2026, 3, 10, 9, i));
        }

        List<Solicitacao> limitadas = repository.relatorioLista(
                "Iporã do Oeste", "", "",
                LocalDateTime.of(2026, 3, 1, 0, 0),
                LocalDateTime.of(2026, 3, 31, 23, 59),
                PageRequest.of(0, 2));

        assertEquals(2, limitadas.size());
    }

    @Test
    void metricasPorSetorAgrupaPorCategoriaEOrdenaPorTotalDesc() {
        Cidadao ipora = cidadao("Eva", "Iporã do Oeste");
        solicitacao(ipora, "Iluminação", "PENDENTE", LocalDateTime.of(2026, 3, 10, 9, 0));
        solicitacao(ipora, "Iluminação", "EM_ANDAMENTO", LocalDateTime.of(2026, 3, 11, 9, 0));
        solicitacao(ipora, "Iluminação", "RESOLVIDO", LocalDateTime.of(2026, 3, 13, 9, 0));
        solicitacao(ipora, "Saúde", "RESOLVIDO", LocalDateTime.of(2026, 3, 12, 9, 0));

        LocalDateTime de = LocalDateTime.of(2026, 3, 1, 0, 0);
        LocalDateTime ate = LocalDateTime.of(2026, 3, 31, 23, 59);

        List<Object[]> linhas = repository.metricasPorSetor("Iporã do Oeste", de, ate);

        assertEquals(2, linhas.size());

        // Iluminação (3 chamados) vem primeiro por causa do ORDER BY COUNT DESC.
        assertEquals("Iluminação", linhas.get(0)[0]);
        assertEquals(3L, ((Number) linhas.get(0)[1]).longValue());
        assertEquals(1L, ((Number) linhas.get(0)[2]).longValue());
        assertEquals(1L, ((Number) linhas.get(0)[3]).longValue());
        assertEquals(1L, ((Number) linhas.get(0)[4]).longValue());

        assertEquals("Saúde", linhas.get(1)[0]);
        assertEquals(1L, ((Number) linhas.get(1)[1]).longValue());
        assertEquals(0L, ((Number) linhas.get(1)[2]).longValue());
        assertEquals(0L, ((Number) linhas.get(1)[3]).longValue());
        assertEquals(1L, ((Number) linhas.get(1)[4]).longValue());
    }
}
