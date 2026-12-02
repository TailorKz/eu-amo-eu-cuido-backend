package com.ipora.api.controller;

import com.ipora.api.config.Perfis;
import com.ipora.api.domain.ConfiguracaoGlobal;
import com.ipora.api.repository.ConfiguracaoGlobalRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Configuração global de "Sistema em Manutenção".
 *
 * O endpoint público (/manutencao) é consumido pelo app mobile e pelo painel
 * web na abertura. Os endpoints de leitura/escrita completos são restritos ao
 * SUPER_ADMIN, que é quem liga/desliga a manutenção pelas Definições.
 */
@RestController
@RequestMapping("/api/configuracao-global")
public class ConfiguracaoGlobalController {

    private static final String MENSAGEM_PADRAO =
            "O sistema está temporariamente em manutenção. Voltaremos em breve.";

    @Autowired
    private ConfiguracaoGlobalRepository repository;

    /**
     * Público. Retorna apenas o necessário para a tela de manutenção.
     * Se ainda não houver registro no banco, devolve o padrão (false).
     */
    @GetMapping("/manutencao")
    public ResponseEntity<ManutencaoResponse> statusManutencao() {
        ConfiguracaoGlobal config = repository.findAll().stream()
                .findFirst()
                .orElseGet(ConfiguracaoGlobal::new);

        return ResponseEntity.ok(new ManutencaoResponse(
                config.isEmManutencao(),
                config.getMensagemManutencao()));
    }

    /** Somente SUPER_ADMIN. Retorna a configuração completa. */
    @PreAuthorize(Perfis.SUPER_ADMIN)
    @GetMapping
    public ResponseEntity<ConfiguracaoGlobal> obter() {
        return ResponseEntity.ok(configuracaoAtual());
    }

    /**
     * Somente SUPER_ADMIN. Atualiza emManutencao e mensagemManutencao.
     * Se não existir registro, cria um novo.
     */
    @PreAuthorize(Perfis.SUPER_ADMIN)
    @PutMapping
    public ResponseEntity<ConfiguracaoGlobal> atualizar(@RequestBody ConfiguracaoGlobalRequest dados) {
        ConfiguracaoGlobal config = configuracaoAtual();
        config.setEmManutencao(dados.emManutencao());

        String mensagem = dados.mensagemManutencao();
        config.setMensagemManutencao(
                mensagem == null || mensagem.isBlank() ? MENSAGEM_PADRAO : mensagem.trim());

        return ResponseEntity.ok(repository.save(config));
    }

    /**
     * Mantém a invariante de existir um único registro: devolve o primeiro do
     * banco ou uma instância nova (não persistida) com os valores padrão.
     */
    private ConfiguracaoGlobal configuracaoAtual() {
        return repository.findAll().stream()
                .findFirst()
                .orElseGet(ConfiguracaoGlobal::new);
    }

    public record ManutencaoResponse(boolean emManutencao, String mensagemManutencao) {
    }

    public record ConfiguracaoGlobalRequest(boolean emManutencao, String mensagemManutencao) {
    }
}
