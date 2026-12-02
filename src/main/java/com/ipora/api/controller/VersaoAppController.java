package com.ipora.api.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Endpoint publico de verificacao de versao do aplicativo mobile.
 *
 * O app consulta esta rota ao abrir e, se a versao instalada for menor que
 * {@code versaoAtual}, mostra um modal opcional de atualizacao. Os links das
 * lojas nao mudam quando o app for transferido de conta: a Play Store usa o
 * package name e a App Store usa o App ID.
 *
 * A versao esta hardcoded por enquanto. No futuro, pode ser movida para
 * {@code application.properties} sem alterar o contrato do JSON.
 */
@RestController
@RequestMapping("/api/versao")
public class VersaoAppController {

    private static final String VERSAO_ATUAL = "1.0.6";
    private static final String VERSAO_MINIMA = "1.0.5";
    private static final String MENSAGEM =
            "Há uma nova versão disponível com melhorias de segurança e novidades.";
    private static final String URL_ANDROID =
            "https://play.google.com/store/apps/details?id=com.tailorkz.euamoeucuido";
    private static final String URL_IOS =
            "https://apps.apple.com/br/app/eu-amo-eu-cuido/id6762488953";

    @GetMapping
    public ResponseEntity<VersaoAppResponse> obterVersao() {
        return ResponseEntity.ok(new VersaoAppResponse(
                VERSAO_ATUAL,
                VERSAO_MINIMA,
                MENSAGEM,
                URL_ANDROID,
                URL_IOS));
    }

    /**
     * Contrato de resposta consumido pelo app. A ordem dos campos no JSON
     * acompanha a ordem de declaracao dos componentes do record.
     */
    public record VersaoAppResponse(
            String versaoAtual,
            String versaoMinima,
            String mensagem,
            String urlAndroid,
            String urlIos) {
    }
}
