package com.guild.app.auth.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.guild.app.characterstatus.service.SyncAccessService;
import com.guild.app.common.enums.Role;
import com.guild.app.common.logging.RequestLogContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private final JwtAuthFilter jwtAuthFilter;
    private final RestSecurityHandlers restSecurityHandlers;
    private final String allowedOrigins;
    private final String metricsScrapeToken;
    private final SyncRequiredFilter syncRequiredFilter;

    public SecurityConfig(
            JwtAuthFilter jwtAuthFilter,
            RestSecurityHandlers restSecurityHandlers,
            SyncAccessService syncAccessService,
            ObjectMapper objectMapper,
            @Value("${guild.cors.allowed-origins}") String allowedOrigins,
            @Value("${guild.metrics.scrape-token:}") String metricsScrapeToken) {
        this.jwtAuthFilter = jwtAuthFilter;
        this.restSecurityHandlers = restSecurityHandlers;
        this.allowedOrigins = allowedOrigins;
        this.metricsScrapeToken = metricsScrapeToken;
        this.syncRequiredFilter = new SyncRequiredFilter(syncAccessService, objectMapper);
    }

    @Bean
    @Order(1)
    SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
                .securityMatcher("/api/**", "/ws/**", "/actuator/**", "/uploads/**")
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .oauth2Login(AbstractHttpConfigurer::disable)
                .oauth2Client(AbstractHttpConfigurer::disable)
                .cors(c -> c.configurationSource(corsConfigurationSource()))
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health").permitAll()
                        // Latency, pool and socket metrics: leadership only.
                        .requestMatchers("/actuator/metrics", "/actuator/metrics/**")
                        .hasAnyRole(Role.ADMINISTRADOR.name(), Role.LIDER.name())
                        // Prometheus format for the collector (Grafana Alloy): static scrape token only.
                        .requestMatchers("/actuator/prometheus")
                        .access(new ScrapeTokenAuthorizationManager(metricsScrapeToken))
                        .requestMatchers("/api/auth/**").permitAll()
                        // Ingestao do cliente CerberusBags: autentica pelo token de pareamento no proprio corpo/header.
                        .requestMatchers(HttpMethod.POST, "/api/character-status/ingest").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/quest-status/ingest").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/quest-status/bd/ingest").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/quest-status/bd/game").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/equipment-status/ingest").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/relic-status/ingest").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/party-invites/pending").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/party-invites/*/done").permitAll()
                        // Status ao vivo da raid pela DLL: so responde a personagem de membro aprovado em raid.
                        .requestMatchers(HttpMethod.POST, "/api/raids/game/status").permitAll()
                        // Janela de mapas da DLL: so responde a personagem de Lider/Administrador.
                        .requestMatchers(HttpMethod.GET, "/api/raids/game/overview").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/ally/game/status").permitAll()
                        // Vida dos PBs ao vivo (Mapa Geral): quem esta perto manda, quem ve pergunta; pelo nome do personagem
                        .requestMatchers(HttpMethod.GET, "/api/pb-live/game").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/pb-live/game").permitAll()
                        // PBs da guilda no painel do jogo: so responde a personagem de membro aprovado.
                        .requestMatchers(HttpMethod.GET, "/api/rotation/bosses/game").permitAll()
                        // Shout no jogo pela DLL: ver/enviar so para personagem de membro aprovado (enviar: Lider/Admin).
                        .requestMatchers(HttpMethod.GET, "/api/shout/game", "/api/shout/game/sender").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/shout/game").permitAll()
                        // Tarja no jogo (DLL 1.91.0): ver = membro aprovado; gravar/remover = Lider/Admin, pelo personagem.
                        .requestMatchers(HttpMethod.GET, "/api/marquee/game").permitAll()
                        // AD no jogo (DLL 1.94.0): o que esta tocando e o MP4.
                        .requestMatchers(HttpMethod.GET, "/api/ads/game", "/api/ads/game/*/file").permitAll()
                        .requestMatchers(HttpMethod.PUT, "/api/marquee/game").permitAll()
                        .requestMatchers(HttpMethod.DELETE, "/api/marquee/game").permitAll()
                        // Lista de membros no jogo pela DLL: so personagem de Lider/Admin (mesma regra do shout).
                        .requestMatchers(HttpMethod.GET, "/api/members/game/roster").permitAll()
                        // Status dos PBs da kbase no painel da DLL: so personagem de membro aprovado.
                        .requestMatchers(HttpMethod.GET, "/api/pb-status/game").permitAll()
                        // Pagina da kbase lida pela DLL escolhida (a Cerberus barra o IP do servidor)
                        .requestMatchers(HttpMethod.POST, "/api/pb-status/game/page").permitAll()
                        // Evento de Ano Novo (DLL 1.96.0): secao da ampulheta, pagina do /tree e quests entregues, pelo personagem.
                        .requestMatchers(HttpMethod.GET, "/api/new-year/game").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/new-year/game/page", "/api/new-year/game/quest").permitAll()
                        // Card de evento no jogo pela DLL: so responde/resgata para personagem de membro aprovado.
                        .requestMatchers(HttpMethod.GET, "/api/events/game").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/events/game/*/claim").permitAll()
                        // Aviso de leilao aberto no jogo pela DLL: so responde a personagem de membro aprovado.
                        .requestMatchers(HttpMethod.GET, "/api/auctions/game", "/api/auctions/game/**").permitAll()
                        // Lance pelo jogo (card de lance superado e janela de leiloes): mesmas regras do site.
                        .requestMatchers(HttpMethod.POST, "/api/auctions/game/*/bid").permitAll()
                        // Video meme no jogo pela DLL: so responde a personagem de membro aprovado.
                        .requestMatchers(HttpMethod.GET, "/api/meme-videos/game").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/meme-videos/game/*/played").permitAll()
                        // Roleta no jogo pela DLL: ver = membro escolhido; montar e girar (DLL 2.4.0) = Lider/Admin, pelo personagem.
                        .requestMatchers(HttpMethod.GET, "/api/roulettes/game", "/api/roulettes/game/members").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/roulettes/game").permitAll()
                        // Municao automatica (DLL 2.9.2): so o personagem do Lider; 404 para os outros.
                        .requestMatchers(HttpMethod.GET, "/api/auto-ammo/game/members").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auto-ammo/game/members/*").permitAll()
                        // Pontos por aproximacao pela DLL da referencia: so responde a personagem de membro aprovado.
                        .requestMatchers(HttpMethod.GET, "/api/proximity-points/game").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/proximity-points/game/*").permitAll()
                        // Check de "Pronto?" da PT pela DLL: o lider (membro aprovado) inicia, a PT responde.
                        .requestMatchers(HttpMethod.GET, "/api/ready-check/game").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/ready-check/game/start", "/api/ready-check/game/*/answer").permitAll()
                        // Janela PARTY da DLL (2.10.0): o proprio membro, o lider da PT e Lider/Administrador, pelo personagem (PartyGameService).
                        .requestMatchers(HttpMethod.GET, "/api/party-game", "/api/party-game/cards").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/party-game/*").permitAll()
                        // Classe dos integrantes da PT pela DLL: so responde a personagem de membro aprovado.
                        .requestMatchers(HttpMethod.GET, "/api/party-class/game").permitAll()
                        // Pecas vestidas: cada DLL manda as suas e le as de outro membro (janela "Equipamentos").
                        .requestMatchers(HttpMethod.GET, "/api/worn-gear/game").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/worn-gear/game").permitAll()
                        // Tradutor do chat pela DLL: so responde a personagem de membro aprovado da lista.
                        .requestMatchers(HttpMethod.GET, "/api/chat-translate/game/access").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/chat-translate/game").permitAll()
                        // Preço do market no tooltip de item pela DLL: so responde a personagem da lista do Lider.
                        .requestMatchers(HttpMethod.GET, "/api/market/game/price", "/api/market/game/access", "/api/market/game/alerts", "/api/game/icon").permitAll()
                        // Fim da CW pela DLL (mensagem do chat): so aceita personagem de membro aprovado.
                        .requestMatchers(HttpMethod.POST, "/api/cw-attendance/game").permitAll()
                        // Loot dos membros lido no chat do sistema pela DLL: so aceita personagem de membro aprovado.
                        .requestMatchers(HttpMethod.POST, "/api/loot/game").permitAll()
                        // Kills e mortes em PvP e a janela do ranking pela DLL: so aceita personagem de membro aprovado.
                        .requestMatchers(HttpMethod.POST, "/api/pvp/game").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/pvp/game", "/api/pvp/game/feed", "/api/pvp/game/version").permitAll()
                        // Versao do killfeed para a DLL 2.2.2-2.3.1 (ate todas se atualizarem).
                        .requestMatchers(HttpMethod.GET, "/api/marker/game").permitAll()
                        // Inventário (5 bolsas) pela DLL: so aceita personagem de membro aprovado.
                        .requestMatchers(HttpMethod.POST, "/api/inventory/game").permitAll()
                        // Rifts no mapa pela DLL (avisos do chat + lista): so aceita personagem de membro aprovado.
                        .requestMatchers(HttpMethod.POST, "/api/rifts/game").permitAll()
                        // /guild unificado pela DLL: so aceita personagem de membro aprovado de uma guild aliada.
                        .requestMatchers(HttpMethod.POST, "/api/guild-chat/game").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/guild-chat/game/roster").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/guild-chat/game/roster").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/chat-groups/game").permitAll()
                        // Mapa de recursos pela DLL: so aceita personagem de membro aprovado.
                        .requestMatchers(HttpMethod.POST, "/api/resources/game").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/pb-history/game").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/quests/ingest").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/quests/live/ingest").permitAll()
                        .requestMatchers("/ws/**").permitAll()
                        // Download da DLL: link aberto direto no navegador (sem o token).
                        .requestMatchers(HttpMethod.GET, "/api/dll/download").permitAll()
                        // Atualizacao automatica: a DLL nao tem login. O arquivo vem assinado e a
                        // DLL so troca se a assinatura bater com a chave publica embutida nela.
                        .requestMatchers(HttpMethod.GET, "/api/dll/update", "/api/dll/update/file").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/seeds/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/catalog/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/uploads/**").permitAll()
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .anyRequest().authenticated())
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(restSecurityHandlers)
                        .accessDeniedHandler(restSecurityHandlers))
                .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class)
                // Depois do JWT (precisa do membro), antes da autorizacao das rotas.
                .addFilterAfter(syncRequiredFilter, JwtAuthFilter.class);
        return http.build();
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource() {
        var config = new CorsConfiguration();
        config.setAllowedOrigins(Arrays.stream(allowedOrigins.split(","))
                .map(String::trim)
                .filter(origin -> !origin.isEmpty())
                .toList());
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("*"));
        // X-Request-Id: shown on server errors so a member can report the exact request.
        // Date: the frontend runs its countdowns on the server clock (a PC can be an hour off).
        config.setExposedHeaders(List.of("Authorization", RequestLogContext.REQUEST_ID_HEADER, "Date"));
        config.setAllowCredentials(true);
        config.setMaxAge(3600L);
        var source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    AuthenticationManager authenticationManager(AuthenticationConfiguration config) throws Exception {
        return config.getAuthenticationManager();
    }
}
