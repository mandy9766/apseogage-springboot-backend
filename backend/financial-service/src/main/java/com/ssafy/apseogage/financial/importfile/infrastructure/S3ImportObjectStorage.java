package com.ssafy.apseogage.financial.importfile.infrastructure;

import com.ssafy.apseogage.financial.common.error.*;
import com.ssafy.apseogage.financial.importfile.domain.*;
import java.net.URI;
import java.time.Duration;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.*;

/** Uses AWS default credentials and an optional MinIO endpoint; no local/mock production fallback. */
@Component
public class S3ImportObjectStorage implements ImportObjectStorage, AutoCloseable {
    private final S3Client client;
    private final String bucket;
    @org.springframework.beans.factory.annotation.Autowired
    public S3ImportObjectStorage(@Value("${S3_BUCKET_NAME:}") String bucket,@Value("${S3_ENDPOINT:}") String endpoint,
            @Value("${S3_PATH_STYLE_ACCESS:false}") boolean pathStyle,@Value("${AWS_REGION:ap-northeast-2}") String region) {
        this.bucket=bucket;
        if(bucket.isBlank()) { client=null; return; }
        var builder=S3Client.builder().region(Region.of(region)).credentialsProvider(DefaultCredentialsProvider.create())
            .forcePathStyle(pathStyle).httpClientBuilder(UrlConnectionHttpClient.builder().connectionTimeout(Duration.ofSeconds(5)).socketTimeout(Duration.ofSeconds(30)))
            .overrideConfiguration(c -> c.apiCallTimeout(Duration.ofSeconds(60)).apiCallAttemptTimeout(Duration.ofSeconds(35)));
        if(!endpoint.isBlank()) builder.endpointOverride(URI.create(endpoint));
        client=builder.build();
    }
    public S3ImportObjectStorage(S3Client client,String bucket) { this.client=client; this.bucket=bucket; }
    @Override public String put(byte[] bytes,String sha256) {
        available();
        if(bytes==null || bytes.length==0 || bytes.length>MAX_BYTES || !ImportDigest.bytes(bytes).equals(sha256)) throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        String key="imports/"+UUID.randomUUID()+"/"+sha256+".xlsx";
        try {
            var response=client.putObject(PutObjectRequest.builder().bucket(bucket).key(key).ifNoneMatch("*")
                .contentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet").metadata(java.util.Map.of("sha256",sha256)).build(),RequestBody.fromBytes(bytes));
            // Version ID, if available, makes later reads immune to a same-key replacement.
            return key + (response.versionId()==null ? "" : "?versionId="+java.net.URLEncoder.encode(response.versionId(),java.nio.charset.StandardCharsets.UTF_8));
        } catch(RuntimeException e) { throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE); }
    }
    @Override public byte[] read(String location) {
        available();
        if(location==null || !location.matches("imports/[a-f0-9-]{36}/[a-f0-9]{64}\\.xlsx(?:\\?versionId=[^\\s]+)?")) throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        String[] parts=location.split("\\?versionId=",2);
        var request=GetObjectRequest.builder().bucket(bucket).key(parts[0]);
        if(parts.length==2) request.versionId(java.net.URLDecoder.decode(parts[1],java.nio.charset.StandardCharsets.UTF_8));
        try(var response=client.getObject(request.build())) {
            if(response.response().contentLength()!=null && response.response().contentLength()>MAX_BYTES) { response.abort(); throw new BusinessException(ErrorCode.FILE_TOO_LARGE); }
            byte[] bytes=response.readNBytes(MAX_BYTES+1);
            if(bytes.length>MAX_BYTES) { response.abort(); throw new BusinessException(ErrorCode.FILE_TOO_LARGE); }
            return bytes;
        } catch(BusinessException e) { throw e; }
        catch(Exception e) { throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE); }
    }
    private void available() { if(client==null || bucket.isBlank()) throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE); }
    @Override public void close() { if(client!=null) client.close(); }
}
