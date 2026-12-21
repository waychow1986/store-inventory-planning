package com.storeplanning.invplan.storage;

import com.storeplanning.invplan.common.DependencyUnavailableException;
import com.storeplanning.invplan.config.AppProperties;
import io.minio.BucketExistsArgs;
import io.minio.GetObjectArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** MinIO 存取：导入原始文件（imports/）与导出文件（exports/）。桶不存在时启动时创建。 */
@Component
public class ObjectStorage implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(ObjectStorage.class);
    private final MinioClient client;
    private final String bucket;

    public ObjectStorage(AppProperties props) {
        String address = props.minio().address();
        String endpoint = address.startsWith("http://") || address.startsWith("https://") ? address : "http://" + address;
        this.client = MinioClient.builder().endpoint(endpoint)
                .credentials(props.minio().accessKey(), props.minio().secretKey()).build();
        this.client.setTimeout(10_000, 60_000, 60_000);
        this.bucket = props.minio().bucket();
    }

    @Override
    public void run(ApplicationArguments args) {
        Thread t = new Thread(() -> {
            try {
                ensureBucket();
            } catch (RuntimeException e) {
                log.warn("启动时无法确认对象存储桶，将在首次使用时重试（{}）", e.getClass().getSimpleName());
            }
        }, "minio-bucket-check");
        t.setDaemon(true);
        t.start();
    }

    public void ensureBucket() {
        try {
            if (!client.bucketExists(BucketExistsArgs.builder().bucket(bucket).build())) {
                client.makeBucket(MakeBucketArgs.builder().bucket(bucket).build());
                log.info("已创建对象存储桶");
            }
        } catch (Exception e) {
            throw new DependencyUnavailableException("对象存储不可用", e);
        }
    }

    public void put(String key, byte[] content, String contentType) {
        try {
            client.putObject(PutObjectArgs.builder().bucket(bucket).object(key)
                    .stream(new ByteArrayInputStream(content), content.length, -1).contentType(contentType).build());
        } catch (Exception e) {
            try {
                ensureBucket();
                client.putObject(PutObjectArgs.builder().bucket(bucket).object(key)
                        .stream(new ByteArrayInputStream(content), content.length, -1).contentType(contentType).build());
            } catch (Exception again) {
                throw new DependencyUnavailableException("对象存储写入失败", again);
            }
        }
    }

    public byte[] get(String key) {
        try (InputStream in = client.getObject(GetObjectArgs.builder().bucket(bucket).object(key).build())) {
            return in.readAllBytes();
        } catch (Exception e) {
            throw new DependencyUnavailableException("对象存储读取失败", e);
        }
    }
}
