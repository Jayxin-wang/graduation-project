package com.hefengji.catalog;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/** 只序列化固定 DTO，不接收任意类型；用可空 TEXT 列兼容升级前的商品。 */
@Converter
public class ProductProvenanceConverter implements AttributeConverter<ProductProvenance, String> {
    private static final ObjectMapper JSON = new ObjectMapper().registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    @Override public String convertToDatabaseColumn(ProductProvenance value) {
        if (value == null) return null;
        try { return JSON.writeValueAsString(value); }
        catch (JsonProcessingException error) { throw new IllegalArgumentException("溯源资料保存失败", error); }
    }
    @Override public ProductProvenance convertToEntityAttribute(String value) {
        if (value == null || value.isBlank()) return null;
        try { return JSON.readValue(value, ProductProvenance.class); }
        catch (JsonProcessingException error) { throw new IllegalArgumentException("溯源资料读取失败", error); }
    }
}
