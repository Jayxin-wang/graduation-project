package com.hefengji.catalog;
import org.springframework.web.bind.annotation.*;

/** 商品浏览不要求登录，仅返回上架商品；所有写操作只在受管理员权限保护的接口提供。 */
@RestController @RequestMapping("/api/catalog")
public class CatalogController {
    private final CatalogService catalog;
    public CatalogController(CatalogService catalog) { this.catalog = catalog; }
    @GetMapping public CatalogDtos.CatalogResponse catalog() { return catalog.catalog(); }
}

