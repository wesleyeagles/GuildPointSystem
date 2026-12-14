package com.guild.app.dll.service;

import com.guild.app.auth.security.MemberPrincipal;
import com.guild.app.characterstatus.entity.CharacterStatus;
import com.guild.app.characterstatus.repository.CharacterStatusRepository;
import com.guild.app.common.enums.AuditLogType;
import com.guild.app.common.enums.MemberStatus;
import com.guild.app.common.enums.Role;
import com.guild.app.common.exception.AppException;
import com.guild.app.common.security.SecurityUtils;
import com.guild.app.dll.DllSignatureVerifier;
import com.guild.app.dll.DllVersion;
import com.guild.app.dll.dto.DllReleaseView;
import com.guild.app.dll.dto.DllUpdateManifest;
import com.guild.app.dll.dto.MemberDllView;
import com.guild.app.dll.dto.DllConnectionView;
import java.time.Instant;
import java.time.Duration;
import java.util.stream.Collectors;
import com.guild.app.dll.entity.DllChannel;
import com.guild.app.dll.entity.DllRelease;
import com.guild.app.dll.repository.DllReleaseRepository;
import com.guild.app.log.service.AuditLogService;
import com.guild.app.member.entity.Member;
import com.guild.app.member.repository.MemberRepository;
import com.guild.app.websocket.WebSocketPublisher;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Versoes da DLL publicadas pela administracao. A mais recente e a que o site oferece para
 * download; quem sincroniza com uma anterior recebe o aviso de desatualizado (nao bloqueia).
 */
@Service
@RequiredArgsConstructor
public class DllReleaseService {

    private static final long MAX_FILE_SIZE = 5L * 1024 * 1024;
    private static final long MAX_DLL_SIZE = 4L * 1024 * 1024;
    private static final List<String> EXTENSIONS = List.of(".rar", ".zip");

    private final DllSignatureVerifier signatureVerifier;
    private final DllReleaseRepository releaseRepository;
    private final CharacterStatusRepository statusRepository;
    private final MemberRepository memberRepository;
    private final AuditLogService auditLogService;
    private final WebSocketPublisher webSocketPublisher;

    @Transactional(readOnly = true)
    public Optional<DllReleaseView> latest() {
        return releaseRepository.findAllViews().stream().findFirst();
    }

    /** Arquivo da versao mais recente (download publico: a DLL e distribuida para todos). */
    @Transactional(readOnly = true)
    public Optional<DllRelease> latestFile() {
        return latestFile(DllChannel.CERBERUS);
    }

    /** Como {@link #latestFile()}, do canal (?channel=allyinfo = o .zip para mandar aos aliados). */
    @Transactional(readOnly = true)
    public Optional<DllRelease> latestFile(String channelText) {
        String channel = channel(channelText);
        return releaseRepository.findViewsByChannel(channel).stream().findFirst()
                .flatMap(view -> releaseRepository.findById(view.id()))
                .map(release -> {
                    byte[] dll = release.getUpdateData();
                    if (dll != null && dll.length > 0) {
                        // Build a download copy without changing the persisted release or auto-update.
                        var download = new DllRelease();
                        download.setFileName(DllChannel.product(channel) + "-" + release.getVersion() + ".zip");
                        try { download.setFileData(zipDll(dll)); }
                        catch (IOException e) { throw new UncheckedIOException(e); }
                        return download;
                    }
                    release.getFileData(); // legacy package-only releases
                    return release;
                });
    }

    /** Desatualizado: sincroniza, existe versao publicada e a dele e anterior (ou sem versao). */
    public static boolean isOutdated(String memberVersion, String latestVersion) {
        if (latestVersion == null) return false;
        return memberVersion == null || DllVersion.compare(memberVersion, latestVersion) < 0;
    }

    /** Versoes publicadas mais novas que a do membro (sem versao = todas). */
    @Transactional(readOnly = true)
    public int releasesNewerThan(String memberVersion) {
        return (int) releaseRepository.findAllViews().stream()
                .filter(r -> memberVersion == null || DllVersion.compare(r.version(), memberVersion) > 0)
                .count();
    }

    @Transactional(readOnly = true)
    public List<DllReleaseView> releases() {
        return releases(DllChannel.CERBERUS);
    }

    @Transactional(readOnly = true)
    public List<DllReleaseView> releases(String channel) {
        SecurityUtils.requireRole(Role.ADMINISTRADOR);
        return releaseRepository.findViewsByChannel(channel(channel));
    }

    /** Canal conhecido ou 400. */
    private static String channel(String text) {
        return DllChannel.parse(text).orElseThrow(() ->
                new AppException("Canal de DLL desconhecido: " + text, HttpStatus.BAD_REQUEST));
    }

    /** Manifesto da atualizacao automatica mais recente (rota publica, lida pela DLL). */
    @Transactional(readOnly = true)
    public Optional<DllUpdateManifest> updateManifest() {
        return updateManifest(DllChannel.CERBERUS);
    }

    /** Manifesto do canal (a allyinfo pergunta com ?channel=allyinfo e só recebe as versões dela). */
    @Transactional(readOnly = true)
    public Optional<DllUpdateManifest> updateManifest(String channel) {
        return releaseRepository.findUpdateManifestsByChannel(channel(channel)).stream().findFirst();
    }

    /** Guarda a última versão com atualização automática por {@link #ANNOUNCE_TTL_MS}: o shout pergunta a cada 5 s por jogador. */
    static final long ANNOUNCE_TTL_MS = 15_000;
    private volatile String announced = "";
    private volatile long announcedAt;

    /**
     * Versão com atualização automática mais recente ("" = nenhuma), para o cabeçalho X-Cerberus-Latest das
     * respostas que a DLL consulta toda hora (shout): quem tem versão anterior se atualiza na hora, sem
     * esperar a verificação de 30 min. Sem consulta ao banco a cada pedido.
     */
    public String announcedVersion() {
        long now = System.currentTimeMillis();
        if (now - announcedAt > ANNOUNCE_TTL_MS) {
            announced = releaseRepository.findUpdateManifests().stream().findFirst().map(DllUpdateManifest::version).orElse("");
            announcedAt = now;
        }
        return announced;
    }

    /** version.dll assinado de uma versao com atualizacao automatica. */
    @Transactional(readOnly = true)
    public Optional<byte[]> updateFile(String version) {
        return updateFile(DllChannel.CERBERUS, version);
    }

    @Transactional(readOnly = true)
    public Optional<byte[]> updateFile(String channel, String version) {
        return releaseRepository.findByChannelAndVersion(channel(channel), version).map(DllRelease::getUpdateData);
    }

    /** Publicacao so com o pacote (.rar/.zip), sem atualizacao automatica. */
    @Transactional
    public DllReleaseView publish(String version, String notes, MultipartFile file) throws IOException {
        return publish(version, notes, file, null, null);
    }

    /**
     * Publica uma versao. Com {@code dll} + {@code signature} (tools/dll-signing.ps1) as DLLs
     * instaladas se atualizam sozinhas; o pacote para download manual e opcional (o site gera
     * um .zip com o version.dll). So com {@code file}: como antes, sem atualizacao automatica.
     */
    @Transactional
    public DllReleaseView publish(String version, String notes, MultipartFile file, MultipartFile dll,
                                  String signature) throws IOException {
        return publish(DllChannel.CERBERUS, version, notes, file, dll, signature);
    }

    /**
     * Como acima, num canal. A allyinfo (DLL dos aliados) tem as versões dela, o "AllyInfo/<versao>" embutido
     * e não avisa ninguém do site: quem se atualiza são só as DLLs dos aliados, pela verificação automática.
     */
    @Transactional
    public DllReleaseView publish(String channelText, String version, String notes, MultipartFile file,
                                  MultipartFile dll, String signature) throws IOException {
        SecurityUtils.requireRole(Role.ADMINISTRADOR);
        String channel = channel(channelText);
        boolean ours = DllChannel.CERBERUS.equals(channel);
        MemberPrincipal actor = SecurityUtils.currentMember();

        String cleanVersion = version == null ? "" : version.trim();
        if (!DllVersion.isValid(cleanVersion)) {
            throw new AppException("Versão inválida. Use números separados por ponto, ex.: 1.2.0.", HttpStatus.BAD_REQUEST);
        }
        if (releaseRepository.existsByChannelAndVersion(channel, cleanVersion)) {
            throw new AppException("A versão " + cleanVersion + " já foi publicada.", HttpStatus.CONFLICT);
        }
        Optional<DllReleaseView> current = releaseRepository.findViewsByChannel(channel).stream().findFirst();
        if (current.isPresent() && DllVersion.compare(cleanVersion, current.get().version()) <= 0) {
            throw new AppException("A nova versão precisa ser maior que a atual (" + current.get().version() + ").",
                    HttpStatus.BAD_REQUEST);
        }
        boolean hasPackage = file != null && !file.isEmpty();
        boolean hasDll = dll != null && !dll.isEmpty();
        if (!hasPackage && !hasDll) {
            throw new AppException("Envie o version.dll assinado (atualização automática) ou o pacote .rar/.zip.",
                    HttpStatus.BAD_REQUEST);
        }

        DllRelease release = new DllRelease();
        release.setVersion(cleanVersion);
        release.setChannel(channel);
        release.setNotes(notes == null || notes.isBlank() ? null : notes.trim());
        if (hasDll) attachSignedDll(release, channel, cleanVersion, dll, signature);

        if (hasPackage) {
            String fileName = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().trim();
            String lower = fileName.toLowerCase(Locale.ROOT);
            if (EXTENSIONS.stream().noneMatch(lower::endsWith)) {
                throw new AppException("Envie a DLL compactada em .rar ou .zip.", HttpStatus.BAD_REQUEST);
            }
            if (file.getSize() > MAX_FILE_SIZE) {
                throw new AppException("O arquivo passa de 5 MB.", HttpStatus.BAD_REQUEST);
            }
            release.setFileName(fileName.length() > 120 ? fileName.substring(fileName.length() - 120) : fileName);
            release.setFileData(file.getBytes());
        } else {
            // Download manual: .zip com o mesmo version.dll assinado.
            release.setFileName(DllChannel.product(channel) + "-" + cleanVersion + ".zip");
            release.setFileData(zipDll(release.getUpdateData()));
        }
        release.setFileSize(release.getFileData().length);
        release.setPublishedBy(memberRepository.getReferenceById(actor.getId()));
        release = releaseRepository.save(release);
        if (ours) announcedAt = 0;   // a DLL fica sabendo da versão nova no próximo shout (ver announcedVersion)

        DllReleaseView view = new DllReleaseView(release.getId(), release.getVersion(), release.getNotes(),
                release.getFileName(), release.getFileSize(), actor.getNickname(), release.getPublishedAt(), hasDll);
        auditLogService.log(AuditLogType.DLL_RELEASED, actor, null,
                Map.of("version", cleanVersion, "fileName", release.getFileName(), "autoUpdate", hasDll,
                        "channel", channel));
        // Todo mundo online recebe o aviso de nova versao na hora (apos o commit). A dos aliados não é para o site.
        if (ours) webSocketPublisher.publishDllRelease(view);
        return view;
    }

    /**
     * Confere o version.dll antes de aceitar: DLL x86 com "CerberusBags/<versao>" embutido e
     * assinatura valida. O que a DLL instalada recusaria, o site recusa na publicacao.
     */
    private void attachSignedDll(DllRelease release, String channel, String version, MultipartFile dll, String signature)
            throws IOException {
        if (dll.getSize() > MAX_DLL_SIZE) {
            throw new AppException("O version.dll passa de 4 MB.", HttpStatus.BAD_REQUEST);
        }
        byte[] bytes = dll.getBytes();
        if (!isX86Dll(bytes)) {
            throw new AppException("O arquivo enviado não é um version.dll (DLL x86).", HttpStatus.BAD_REQUEST);
        }
        String product = DllChannel.product(channel);
        if (!containsUserAgent(bytes, product, version)) {
            throw new AppException("O version.dll não é da versão " + version
                    + " (não tem " + product + "/" + version + " embutido).", HttpStatus.BAD_REQUEST);
        }
        if (signature == null || signature.isBlank()) {
            throw new AppException("Envie a assinatura (version.dll.sig) gerada pelo dll-signing.ps1.",
                    HttpStatus.BAD_REQUEST);
        }
        String sha256 = DllSignatureVerifier.sha256Hex(bytes);
        if (!signatureVerifier.verify(version, sha256, signature)) {
            throw new AppException("Assinatura inválida para este version.dll e esta versão. Assine de novo com "
                    + "dll-signing.ps1 -Sign -Version " + version + ".", HttpStatus.BAD_REQUEST);
        }
        release.setUpdateData(bytes);
        release.setUpdateSize(bytes.length);
        release.setUpdateSha256(sha256);
        release.setUpdateSignature(signature.trim());
    }

    static boolean isX86Dll(byte[] dll) {
        if (dll.length < 0x400 || dll[0] != 'M' || dll[1] != 'Z') return false;
        int pe = ByteBuffer.wrap(dll, 0x3C, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
        if (pe < 0 || pe > dll.length - 24 || dll[pe] != 'P' || dll[pe + 1] != 'E' || dll[pe + 2] != 0 || dll[pe + 3] != 0) {
            return false;
        }
        ByteBuffer header = ByteBuffer.wrap(dll).order(ByteOrder.LITTLE_ENDIAN);
        return (header.getShort(pe + 4) & 0xFFFF) == 0x14C && (header.getShort(pe + 22) & 0x2000) != 0;
    }

    /** User-Agent UTF-16 com terminador: "1.2" nao casa com "1.2.0". */
    static boolean containsUserAgent(byte[] dll, String version) {
        return containsUserAgent(dll, "CerberusBags", version);
    }

    static boolean containsUserAgent(byte[] dll, String product, String version) {
        byte[] ua = (product + "/" + version + "\0").getBytes(StandardCharsets.UTF_16LE);
        outer:
        for (int i = 0; i + ua.length <= dll.length; i++) {
            for (int j = 0; j < ua.length; j++) if (dll[i + j] != ua[j]) continue outer;
            return true;
        }
        return false;
    }

    private static byte[] zipDll(byte[] dll) throws IOException {
        var out = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(out);
             var notices = DllReleaseService.class.getResourceAsStream("/licenses/MinGW-w64-runtime.txt")) {
            if (notices == null) throw new IOException("Missing runtime license notices");
            zip.setComment(new String(notices.readAllBytes(), StandardCharsets.UTF_8));
            zip.putNextEntry(new ZipEntry("version.dll"));
            zip.write(dll);
            zip.closeEntry();
        }
        return out.toByteArray();
    }

    /** Three minutes cover missed one-minute uploads; this is recent telemetry, not a login guarantee. */
    @Transactional(readOnly = true)
    public List<DllConnectionView> connections() {
        SecurityUtils.requireRole(Role.ADMINISTRADOR);
        Map<String, CharacterStatus> byCharacter = new HashMap<>();
        for (CharacterStatus status : statusRepository.findByUpdatedAtAfter(Instant.now().minus(Duration.ofMinutes(3)))) {
            if (status.getUploadIp() == null || status.getMember().getStatus() != MemberStatus.APROVADO) continue;
            byCharacter.merge(status.getCharacterName().toLowerCase(Locale.ROOT), status,
                    (a, b) -> a.getUpdatedAt().isAfter(b.getUpdatedAt()) ? a : b);
        }
        var counts = byCharacter.values().stream().collect(Collectors.groupingBy(CharacterStatus::getUploadIp, Collectors.counting()));
        return byCharacter.values().stream().map(s -> new DllConnectionView(s.getMember().getId(),
                        s.getMember().getNickname(), s.getCharacterName(), s.getUploadIp(), s.getUpdatedAt(),
                        s.getDllVersion(), counts.get(s.getUploadIp())))
                .sorted(Comparator.comparing(DllConnectionView::ip)
                        .thenComparing(DllConnectionView::character, String.CASE_INSENSITIVE_ORDER)).toList();
    }

    /** Versao da DLL de cada membro aprovado, pelo envio mais recente de qualquer personagem. */
    @Transactional(readOnly = true)
    public List<MemberDllView> members() {
        SecurityUtils.requireRole(Role.ADMINISTRADOR);
        String latestVersion = latest().map(DllReleaseView::version).orElse(null);

        Map<Long, CharacterStatus> lastByMember = new HashMap<>();
        for (CharacterStatus status : statusRepository.findAll()) {
            lastByMember.merge(status.getMember().getId(), status,
                    (a, b) -> a.getUpdatedAt().isAfter(b.getUpdatedAt()) ? a : b);
        }
        return memberRepository.findByStatusOrderByPointsDesc(MemberStatus.APROVADO).stream()
                .map(member -> toView(member, lastByMember.get(member.getId()), latestVersion))
                .sorted(Comparator.comparing(MemberDllView::nickname, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    private static MemberDllView toView(Member member, CharacterStatus last, String latestVersion) {
        String version = last != null ? last.getDllVersion() : null;
        return new MemberDllView(member.getId(), member.getNickname(), version,
                last != null ? last.getUpdatedAt() : null,
                last != null && isOutdated(version, latestVersion));
    }
}
