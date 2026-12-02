package com.ipora.api.dto;

import com.ipora.api.domain.Cidadao;
import com.ipora.api.domain.Solicitacao;

import java.time.LocalDateTime;

/**
 * Representacao segura de uma solicitacao para as rotas de leitura.
 *
 * <p>Substitui o retorno direto da entidade JPA {@link Solicitacao}, que
 * arrastava o {@link Cidadao} completo (pushToken, codigoVerificacao, hash de
 * senha, IP de aceite de termos, etc.) para o JSON. O {@code cidadao} aninhado
 * expoe apenas os campos nao sensiveis, preservando os nomes que o app antigo
 * ja consome ({@code cidadao.nome}, {@code cidadao.telefone}).
 */
public class SolicitacaoResumoDTO {

    private Long id;
    private String categoria;
    private String localizacao;
    private Double latitude;
    private Double longitude;
    private String observacao;
    private String urlImagem;
    private String urlImagemResolvida;
    private String protocolo;
    private String status;
    private LocalDateTime dataCriacao;
    private String resposta;
    private CidadaoResumo cidadao;

    public SolicitacaoResumoDTO() {
    }

    public SolicitacaoResumoDTO(Solicitacao s) {
        this.id = s.getId();
        this.categoria = s.getCategoria();
        this.localizacao = s.getLocalizacao();
        this.latitude = s.getLatitude();
        this.longitude = s.getLongitude();
        this.observacao = s.getObservacao();
        this.urlImagem = s.getUrlImagem();
        this.urlImagemResolvida = s.getUrlImagemResolvida();
        this.protocolo = s.getProtocolo();
        this.status = s.getStatus();
        this.dataCriacao = s.getDataCriacao();
        this.resposta = s.getResposta();
        this.cidadao = s.getCidadao() == null ? null : new CidadaoResumo(s.getCidadao());
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getCategoria() { return categoria; }
    public void setCategoria(String categoria) { this.categoria = categoria; }

    public String getLocalizacao() { return localizacao; }
    public void setLocalizacao(String localizacao) { this.localizacao = localizacao; }

    public Double getLatitude() { return latitude; }
    public void setLatitude(Double latitude) { this.latitude = latitude; }

    public Double getLongitude() { return longitude; }
    public void setLongitude(Double longitude) { this.longitude = longitude; }

    public String getObservacao() { return observacao; }
    public void setObservacao(String observacao) { this.observacao = observacao; }

    public String getUrlImagem() { return urlImagem; }
    public void setUrlImagem(String urlImagem) { this.urlImagem = urlImagem; }

    public String getUrlImagemResolvida() { return urlImagemResolvida; }
    public void setUrlImagemResolvida(String urlImagemResolvida) { this.urlImagemResolvida = urlImagemResolvida; }

    public String getProtocolo() { return protocolo; }
    public void setProtocolo(String protocolo) { this.protocolo = protocolo; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public LocalDateTime getDataCriacao() { return dataCriacao; }
    public void setDataCriacao(LocalDateTime dataCriacao) { this.dataCriacao = dataCriacao; }

    public String getResposta() { return resposta; }
    public void setResposta(String resposta) { this.resposta = resposta; }

    public CidadaoResumo getCidadao() { return cidadao; }
    public void setCidadao(CidadaoResumo cidadao) { this.cidadao = cidadao; }

    /**
     * Subconjunto nao sensivel do cidadao, espelhando os campos que o app
     * consome no detalhe do chamado ({@code nome}, {@code telefone}, {@code id}
     * e {@code cidade}).
     */
    public static class CidadaoResumo {
        private Long id;
        private String nome;
        private String telefone;
        private String perfil;
        private String setorAtuacao;
        private String cidade;
        private Boolean bloqueado;
        private LocalDateTime dataCadastro;

        public CidadaoResumo() {
        }

        public CidadaoResumo(Cidadao c) {
            this.id = c.getId();
            this.nome = c.getNome();
            this.telefone = c.getTelefone();
            this.perfil = c.getPerfil();
            this.setorAtuacao = c.getSetorAtuacao();
            this.cidade = c.getCidade();
            this.bloqueado = c.getBloqueado();
            this.dataCadastro = c.getDataCadastro();
        }

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }

        public String getNome() { return nome; }
        public void setNome(String nome) { this.nome = nome; }

        public String getTelefone() { return telefone; }
        public void setTelefone(String telefone) { this.telefone = telefone; }

        public String getPerfil() { return perfil; }
        public void setPerfil(String perfil) { this.perfil = perfil; }

        public String getSetorAtuacao() { return setorAtuacao; }
        public void setSetorAtuacao(String setorAtuacao) { this.setorAtuacao = setorAtuacao; }

        public String getCidade() { return cidade; }
        public void setCidade(String cidade) { this.cidade = cidade; }

        public Boolean getBloqueado() { return bloqueado; }
        public void setBloqueado(Boolean bloqueado) { this.bloqueado = bloqueado; }

        public LocalDateTime getDataCadastro() { return dataCadastro; }
        public void setDataCadastro(LocalDateTime dataCadastro) { this.dataCadastro = dataCadastro; }
    }
}
