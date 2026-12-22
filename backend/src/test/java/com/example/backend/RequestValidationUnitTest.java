package com.example.backend;

import com.example.backend.dto.ArticleSaveDTO;
import com.example.backend.dto.BrandSaveDTO;
import com.example.backend.dto.CheckUsernameDTO;
import com.example.backend.dto.DeviceSaveDTO;
import com.example.backend.dto.DeviceSkuSaveDTO;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RequestValidationUnitTest {

    private static final ValidatorFactory FACTORY = Validation.buildDefaultValidatorFactory();
    private final Validator validator = FACTORY.getValidator();

    @AfterAll
    static void closeValidator() {
        FACTORY.close();
    }

    @Test
    void deviceAndSkuMustFitDecimalColumn() {
        DeviceSaveDTO device = new DeviceSaveDTO();
        device.setName("测试机型");
        device.setBrand("测试品牌");
        device.setSlug("test-phone");
        device.setCategory("phones");
        DeviceSkuSaveDTO sku = new DeviceSkuSaveDTO();
        device.setSkus(List.of(sku));
        for (String price : List.of("0", "99999999.99", "-1", "100000000", "0.001")) {
            device.setPriceValue(new BigDecimal(price));
            sku.setPriceValue(device.getPriceValue());
            int expected = price.equals("0") || price.equals("99999999.99") ? 0 : 2;
            assertEquals(expected, validator.validate(device).size(), price);
        }
        for (String month : List.of("", "2026-01", "2026-12")) {
            device.setReleased(month);
            assertTrue(validator.validateProperty(device, "released").isEmpty());
        }
        device.setReleased("2026-13");
        assertFalse(validator.validateProperty(device, "released").isEmpty());
    }

    @Test
    void articleStatusCanBeOmittedButNotExplicitlyNull() {
        ArticleSaveDTO article = new ArticleSaveDTO();
        article.setCategory("review");
        article.setTitle("评测");
        article.setContent("正文");
        assertTrue(validator.validate(article).isEmpty());
        article.setStatus(null);
        article.setRelatedDeviceId(0L);
        assertEquals(2, validator.validate(article).size());
    }

    @Test
    void rejectUnknownRelationshipsAndLongUsernames() {
        BrandSaveDTO brand = new BrandSaveDTO();
        brand.setName("测试品牌");
        assertTrue(validator.validate(brand).isEmpty());
        brand.setRelationType("unknown");
        assertFalse(validator.validate(brand).isEmpty());
        CheckUsernameDTO dto = new CheckUsernameDTO();
        dto.setUsername("   ");
        assertTrue(validator.validate(dto).isEmpty());
        dto.setUsername("a".repeat(33));
        assertFalse(validator.validate(dto).isEmpty());
    }
}
