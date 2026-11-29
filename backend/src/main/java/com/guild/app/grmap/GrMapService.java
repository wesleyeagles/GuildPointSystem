package com.guild.app.grmap;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.guild.app.common.exception.AppException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Set;

@Service
public class GrMapService {
    static final Set<String> FILES=Set.of("index.html","three.min.js","geometry.js","data.js","navigation.js",
        "routes-ui.js","interior.js","structures.js","structure-controls.js");
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Path root;
    public GrMapService(JdbcTemplate jdbc,ObjectMapper json,@Value("${guild.gr-map.root:${GR_MAP_ROOT:}}") String root){
        this.jdbc=jdbc;this.json=json;this.root=root.isBlank()?null:Path.of(root).toAbsolutePath().normalize();
    }
    public boolean allowed(long id){
        return Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM gr_map_viewer v JOIN member m ON m.id=v.member_id
            WHERE m.id=? AND m.status='APROVADO' AND m.profile_complete=true
            AND m.deleted_at IS NULL AND m.suspended_at IS NULL)
            """,Boolean.class,id));
    }
    void require(long id){if(!allowed(id))throw new AppException("Acesso ao mapa não autorizado.",HttpStatus.FORBIDDEN);}
    record Current(String id,JsonNode manifest){}
    record Asset(String content,String sha256){}
    public Current current(long member){
        require(member);
        try{
            if(root==null)throw new IOException("Not configured");
            String id=Files.readString(root.resolve("current.txt"),StandardCharsets.UTF_8).strip();
            return new Current(id,manifest(id));
        }catch(IOException e){throw unavailable();}
    }
    private Path snapshot(String id)throws IOException{
        if(root==null||!id.matches("[a-zA-Z0-9][a-zA-Z0-9_-]{0,79}"))throw new IOException("Invalid snapshot");
        Path base=root.toRealPath(),dir=base.resolve(id).toRealPath();
        if(!dir.startsWith(base)||!Files.isDirectory(dir))throw new IOException("Outside snapshot root");
        return dir;
    }
    private JsonNode manifest(String id)throws IOException{
        Path dir=snapshot(id),file=dir.resolve("manifest.json").toRealPath();
        if(!file.startsWith(dir)||Files.size(file)>65536)throw new IOException("Invalid manifest");
        JsonNode m=json.readTree(Files.readString(file));
        Set<String> keys=new java.util.HashSet<>();m.path("files").fieldNames().forEachRemaining(keys::add);
        if(m.path("schema").asInt()!=1||m.path("map").asInt()!=55||!keys.equals(FILES))throw new IOException("Invalid schema");
        return m;
    }
    public Asset asset(long member,String id,String name){
        require(member);
        if(!FILES.contains(name))throw new AppException("Arquivo indisponível.",HttpStatus.NOT_FOUND);
        try{
            JsonNode m=manifest(id);Path dir=snapshot(id),file=dir.resolve(name).toRealPath();
            if(!file.startsWith(dir)||Files.size(file)>40L*1024*1024)throw new IOException("Invalid asset");
            byte[] bytes=Files.readAllBytes(file);
            String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            if(!hash.equals(m.path("files").path(name).asText()))throw new IOException("Hash mismatch");
            return new Asset(new String(bytes,StandardCharsets.UTF_8),hash);
        }catch(IOException|java.security.NoSuchAlgorithmException e){throw unavailable();}
    }
    private AppException unavailable(){return new AppException("Snapshot privado indisponível; tente novamente após a publicação.",HttpStatus.SERVICE_UNAVAILABLE);}
}
