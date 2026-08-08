package com.echoes.web.infrastructure.storage;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.file.Path;

/** 存储配置。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@ConfigurationProperties(prefix = "echoes.storage")
public class StorageProperties {

    /**
     * 媒体文件的存放根目录。目录下会自动分出 originals/ thumbnails/ staging/ 三个子目录。
     *
     * <p>生产环境必须指向一块容量充足、有备份的磁盘（spec 00 已知风险「存储容量」）。
     */
    private Path root;
}
