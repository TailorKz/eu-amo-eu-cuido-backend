package com.ipora.api.controller;

import com.ipora.api.config.Perfis;
import com.ipora.api.domain.Cidadao;
import com.ipora.api.domain.ConfiguracaoPrefeitura;
import com.ipora.api.repository.ConfiguracaoRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/configuracoes")
public class ConfiguracaoController {

    @Autowired
    private ConfiguracaoRepository repository;

    @Autowired
    private com.ipora.api.repository.CidadaoRepository cidadaoRepository;

    @Autowired
    private com.ipora.api.service.ExpoNotificationService expoNotificationService;

    /**
     * ISOLAMENTO DE TENANT: libera a escrita/alerta somente para o SUPER_ADMIN
     * ou para a equipe da propria cidade. Impede que um gestor altere a
     * configuracao (ou dispare alerta) de outro municipio.
     */
    private boolean podeAlterarConfiguracaoDe(String cidade) {
        if ("SUPER_ADMIN".equals(com.ipora.api.config.UsuarioAtual.perfil())) {
            return true;
        }
        return com.ipora.api.config.UsuarioAtual.mesmaCidade(
                com.ipora.api.config.UsuarioAtual.cidade(), cidade);
    }

    @GetMapping
    public ResponseEntity<ConfiguracaoPrefeitura> obterConfiguracao(@RequestParam String cidade) {
        Optional<ConfiguracaoPrefeitura> configOpt = repository.findByCidade(cidade);

        if (configOpt.isEmpty()) {
            // CORREÇÃO DE SEGURANÇA: O método GET é APENAS LEITURA.
            // Montamos a configuração padrão apenas na MEMÓRIA para o Frontend não travar,
            // mas NÃO usamos o repository.save() para não poluir o banco de dados.

            ConfiguracaoPrefeitura configPadrao = new ConfiguracaoPrefeitura();
            configPadrao.setCidade(cidade);
            configPadrao.setPopUpAtivo(false);
            configPadrao.setPopUpApenasUmaVez(true);
            configPadrao.setTituloPopUp("Bem-vindo a " + cidade + "!");
            configPadrao.setMensagemPopUp("Mantenha a nossa cidade limpa.");
            configPadrao.setImagemPopUp("");
            configPadrao.setImagemFundoLogin("");
            configPadrao.setLatitudeCentro(-26.9877);
            configPadrao.setLongitudeCentro(-53.5350);
            configPadrao.setRaioAtendimentoKm(25.0);

            return ResponseEntity.ok(configPadrao);
        }

        return ResponseEntity.ok(configOpt.get());
    }

    // Escrita de configuracao: so o painel usa. O app so faz GET.
    @PreAuthorize(Perfis.EQUIPE)
    @PutMapping
    public ResponseEntity<ConfiguracaoPrefeitura> atualizarConfiguracao(
            @RequestParam String cidade,
            @RequestBody ConfiguracaoPrefeitura dados) {

        // ISOLAMENTO DE TENANT: impede que um gestor de uma cidade altere a
        // configuracao de outra. SUPER_ADMIN passa (implanta novas cidades).
        if (!podeAlterarConfiguracaoDe(cidade)) {
            return ResponseEntity.status(403).build();
        }

        // 1. Procura a configuração. Se não existir (nova cidade), cria uma nova instância
        ConfiguracaoPrefeitura config = repository.findByCidade(cidade)
                .orElse(new ConfiguracaoPrefeitura());

        // 2. Preenche os dados
        config.setCidade(cidade);
        config.setImagemFundoLogin(dados.getImagemFundoLogin());
        config.setLogoUrl(dados.getLogoUrl());
        config.setBrasaoUrl(dados.getBrasaoUrl());
        config.setLatitudeCentro(dados.getLatitudeCentro());
        config.setLongitudeCentro(dados.getLongitudeCentro());
        config.setRaioAtendimentoKm(dados.getRaioAtendimentoKm());
        config.setTituloPopUp(dados.getTituloPopUp());
        config.setMensagemPopUp(dados.getMensagemPopUp());
        config.setPopUpAtivo(dados.isPopUpAtivo());
        config.setPopUpApenasUmaVez(dados.isPopUpApenasUmaVez());
        config.setImagemPopUp(dados.getImagemPopUp());

        // 3. Salva no banco de dados. Se era nova, o JPA faz INSERT. Se já existia, faz UPDATE.
        return ResponseEntity.ok(repository.save(config));
    }

    // Dispara push para TODOS os cidadaos da cidade: nunca pode ser usado por cidadao.
    @PreAuthorize(Perfis.EQUIPE)
    @PostMapping("/enviar-alerta")
    public ResponseEntity<String> enviarAlertaGeral(
            @RequestParam String titulo,
            @RequestParam String mensagem,
            @RequestParam String cidade) {

        // ISOLAMENTO DE TENANT: um gestor nao pode disparar alerta para outra
        // cidade. SUPER_ADMIN passa (acesso total).
        if (!podeAlterarConfiguracaoDe(cidade)) {
            return ResponseEntity.status(403).build();
        }

        List<Cidadao> todosCidadaos = cidadaoRepository.findByCidade(cidade);

        // Coleta todos os tokens válidos e apaga os repetidos (.distinct)
        List<String> tokensUnicos = todosCidadaos.stream()
                .map(Cidadao::getPushToken)
                .filter(t -> t != null && t.startsWith("ExponentPushToken"))
                .distinct() //
                .collect(Collectors.toList());

        // Envia de uma só vez
        if (!tokensUnicos.isEmpty()) {
            expoNotificationService.enviarNotificacao(tokensUnicos, titulo, mensagem);
        }

        return ResponseEntity.ok("Alerta enviado com sucesso para " + tokensUnicos.size() + " dispositivos da cidade de " + cidade + "!");
    }
    @GetMapping("/todas")
    public ResponseEntity<List<String>> listarCidadesAtivas() {
        return ResponseEntity.ok(repository.listarTodasCidades());
    }
}