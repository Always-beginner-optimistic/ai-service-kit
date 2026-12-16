package io.github.alwaysbeginner.aiservicekit.tag;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 三段式匹配的两个阈值。为什么是两个而不是一个：只给一个数，要么放进来一堆
 * 差不多但不该收的词，要么逼审核的人去翻一堆一眼就该扔的垃圾。
 *
 * @param autoMatchAt 达到或超过这个分数，直接把词典里的标签写上去
 * @param reviewFrom  达到或超过这个分数（但低于 autoMatchAt），排进人工审核
 */
@ConfigurationProperties(prefix = "demo.tag")
public record TagMatchProperties(
        @DefaultValue("0.79") double autoMatchAt,
        @DefaultValue("0.50") double reviewFrom
) {

    public TagMatchProperties {
        if (reviewFrom >= autoMatchAt) {
            throw new IllegalArgumentException("reviewFrom 必须小于 autoMatchAt");
        }
    }
}
