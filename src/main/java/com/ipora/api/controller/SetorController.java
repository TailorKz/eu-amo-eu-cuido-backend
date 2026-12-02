package com.ipora.api.controller;

import com.ipora.api.config.Perfis;
import com.ipora.api.config.UsuarioAtual;
import com.ipora.api.domain.Setor;
import com.ipora.api.dto.SetorResponseDTO;
import com.ipora.api.repository.SetorRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.net.URL;
import java.util.List;

@RestController
@RequestMapping("/api/setores")
public class SetorController {

    @Autowired
    private SetorRepository repository;

    @Autowired
    private com.ipora.api.repository.CidadaoRepository cidadaoRepository;

    @GetMapping
    public ResponseEntity<List<Setor>> listarSetores(@RequestParam String cidade) {
        // Ordena pelo campo `ordem` (definido no painel), com ID como desempate.
        // O app mobile consome esta lista ja ordenada e nao reordena no cliente.
        List<Setor> setores = repository.findByCidadeOrdenado(cidade);

        // Se a tabela estiver vazia PARA ESTA CIDADE, cria os setores na ordem de prioridade correta
        if (setores.isEmpty()) {
            criarPadroes(cidade);

            // Recarrega ja com a ordenacao cravada
            setores = repository.findByCidadeOrdenado(cidade);
        }

        // --- CORREÇÃO DINÂMICA E BLINDADA PARA O ANDROID (BYPASS DA LOJA) ---
        for (Setor setor : setores) {
            if (setor.getIcone() != null && setor.getIcone().trim().startsWith("http")) {
                try {
                    // 1. Remove espaços ou quebras de linha acidentais nas pontas da URL
                    String urlLimpa = setor.getIcone().trim();

                    // 2. Conversão nativa do Java (100% à prova de falhas de biblioteca)
                    URL url = new URL(urlLimpa);
                    URI uri = new URI(url.getProtocol(), url.getUserInfo(), url.getHost(), url.getPort(), url.getPath(), url.getQuery(), url.getRef());

                    setor.setIcone(uri.toASCIIString());
                } catch (Exception e) {
                    // Se a URL for inválida e falhar, devolve pelo menos sem os espaços ocultos nas pontas
                    setor.setIcone(setor.getIcone().trim());
                }
            }
        }

        return ResponseEntity.ok(setores);
    }

    private void criarPadroes(String cidade) {
        String[] nomes = {
                "Infraestrutura",
                "Iluminação Pública",
                "Urbanismo",
                "Limpeza Urbana",
                "Saneamento e Água",
                "Saúde Pública"
        };
        for (int i = 0; i < nomes.length; i++) {
            // TODO: substituir o placeholder "https://..." por um ícone real
            // (armazenado no S3/CDN) antes do lançamento da listagem de setores.
            Setor s = new Setor(nomes[i], "https://...", cidade);
            s.setOrdem(i);
            repository.save(s);
        }
    }

    /**
     * Salva a ordem de exibicao dos setores. Recebe apenas a lista de IDs na
     * ordem desejada e reescreve o campo `ordem` de 0 a N-1.
     *
     * ISOLAMENTO DE TENANT: a cidade nao vem da query. A query existe so para
     * o GET /api/setores, que e publico. Aqui a cidade e derivada do setor no
     * banco, e so aceitamos setores que pertencem a cidade do usuario logado
     * (super admin pode reordenar qualquer cidade). Confiar na string enviada
     * pelo painel ja causou 403 em operacao legitima.
     */
    @PreAuthorize(Perfis.EQUIPE)
    @PutMapping("/ordem")
    public ResponseEntity<?> salvarOrdem(@RequestBody List<Long> idsNaOrdem) {

        if (idsNaOrdem == null) {
            return ResponseEntity.badRequest().body("Lista de IDs invalida.");
        }
        for (Long id : idsNaOrdem) {
            if (id == null) {
                return ResponseEntity.badRequest().body("Lista de IDs invalida.");
            }
        }

        // O nome do perfil e literal ("SUPER_ADMIN"). Perfis.SUPER_ADMIN e a
        // expressao SpEL do @PreAuthorize e nunca casaria com o perfil.
        boolean superAdmin = "SUPER_ADMIN".equals(UsuarioAtual.perfil());

        // Cidade vem do token (via id do principal), nunca da requisicao.
        Long meuId = UsuarioAtual.id();
        String cidadeDoUsuario = meuId == null
                ? null
                : cidadaoRepository.findById(meuId).map(com.ipora.api.domain.Cidadao::getCidade).orElse(null);

        if (cidadeDoUsuario == null) {
            return ResponseEntity.status(403).body("Usuario sem cidade definida.");
        }

        java.util.Map<Long, Integer> posicaoPorId = new java.util.HashMap<>();
        for (int i = 0; i < idsNaOrdem.size(); i++) {
            posicaoPorId.put(idsNaOrdem.get(i), i);
        }

        java.util.List<Setor> setoresParaGravar = new java.util.ArrayList<>();
        for (Long id : posicaoPorId.keySet()) {
            Setor setor = repository.findById(id).orElse(null);
            if (setor == null) {
                return ResponseEntity.badRequest().body("Setor " + id + " nao existe.");
            }
            if (!superAdmin && !UsuarioAtual.mesmaCidade(setor.getCidade(), cidadeDoUsuario)) {
                return ResponseEntity.status(403).body("Setor nao pertence a sua cidade.");
            }
            setor.setOrdem(posicaoPorId.get(id));
            setoresParaGravar.add(setor);
        }

        repository.saveAll(setoresParaGravar);

        // Devolve na ordem salva, usando a cidade real dos setores gravados.
        java.util.List<Setor> resultado = new java.util.ArrayList<>();
        for (Setor s : setoresParaGravar) {
            resultado.add(s);
        }
        resultado.sort(java.util.Comparator.comparing(
                s -> s.getOrdem() == null ? Integer.MAX_VALUE : s.getOrdem()));
        return ResponseEntity.ok(resultado);
    }

    // Abaixo: alteracoes de setor. O app mobile so faz GET /api/setores
    // (leitura, para cidadao e equipe), entao trancar a escrita nao
    // afeta nenhum usuario existente.

    /**
     * ISOLAMENTO DE TENANT: o usuario logado so pode gravar setores da propria
     * cidade. SUPER_ADMIN (criado por cidade no painel) mantem acesso total,
     * inclusive para implantar uma cidade nova.
     */
    private boolean isSuperAdmin() {
        return "SUPER_ADMIN".equals(UsuarioAtual.perfil());
    }

    /**
     * True quando o usuario pode mexer no setor informado: SUPER_ADMIN passa,
     * demais perfis precisam pertencer a mesma cidade do setor.
     */
    private boolean podeAlterarSetor(Setor setor) {
        if (setor == null) {
            return false;
        }
        if (isSuperAdmin()) {
            return true;
        }
        return UsuarioAtual.mesmaCidade(UsuarioAtual.cidade(), setor.getCidade());
    }

    @PreAuthorize(Perfis.EQUIPE)
    @PostMapping
    public ResponseEntity<SetorResponseDTO> criarSetor(@RequestBody Setor setor) {
        // ISOLAMENTO DE TENANT: ignora a cidade enviada no corpo e grava SEMPRE
        // a cidade do usuario logado, impedindo que um gestor crie setores em
        // outro municipio. O SUPER_ADMIN (que implanta cidades) mantem a cidade
        // informada, ja que nao possui uma cidade fixa no token.
        if (!isSuperAdmin()) {
            String cidadeDoUsuario = UsuarioAtual.cidade();
            if (cidadeDoUsuario == null) {
                return ResponseEntity.status(403).build();
            }
            setor.setCidade(cidadeDoUsuario);
        }

        // Setor novo nasce no fim da lista: a ordem e sempre definida no painel.
        setor.setOrdem(repository.findByCidadeOrdenado(setor.getCidade()).size());
        return ResponseEntity.ok(new SetorResponseDTO(repository.save(setor)));
    }

    @PreAuthorize(Perfis.EQUIPE)
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deletarSetor(@PathVariable Long id) {
        var opt = repository.findById(id);
        if (opt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        if (!podeAlterarSetor(opt.get())) {
            return ResponseEntity.status(403).build();
        }
        repository.deleteById(id);
        return ResponseEntity.noContent().build();
    }

    @PreAuthorize(Perfis.EQUIPE)
    @PutMapping("/{id}")
    public ResponseEntity<SetorResponseDTO> atualizarSetor(@PathVariable Long id, @RequestBody Setor setorAtualizado) {
        var opt = repository.findById(id);
        if (opt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        Setor setor = opt.get();
        if (!podeAlterarSetor(setor)) {
            return ResponseEntity.status(403).build();
        }

        setor.setNome(setorAtualizado.getNome());
        setor.setIcone(setorAtualizado.getIcone());
        setor.setLink(setorAtualizado.getLink());
        // A cidade nao e alterada pelo PUT: permanece a original, evitando que
        // o corpo mova um setor para outra cidade.
        return ResponseEntity.ok(new SetorResponseDTO(repository.save(setor)));
    }
}