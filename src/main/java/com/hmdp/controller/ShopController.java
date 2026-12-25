package com.hmdp.controller;


import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hmdp.annotation.RateLimiter;
import com.hmdp.dto.Result;
import com.hmdp.entity.Shop;
import com.hmdp.service.IShopService;
import com.hmdp.utils.SystemConstants;
import org.springframework.web.bind.annotation.*;

import javax.annotation.Resource;


@RestController
@RequestMapping("/shop")
public class ShopController {

    @Resource
    public IShopService shopService;

    
    @RateLimiter(key = "shop:query", windowSeconds = 1, count = 20, dimension = "ip")
    @GetMapping("/{id}")
    public Result queryShopById(@PathVariable("id") Long id) throws InterruptedException {
        return shopService.queryById(id);
    }

    
    @PostMapping
    public Result saveShop(@RequestBody Shop shop) {
        if (!shopService.save(shop)) {
            return Result.fail("新增店铺失败");
        }
        return Result.ok(shop.getId());
    }

    
    @PutMapping
    public Result updateShop(@RequestBody Shop shop) {

        return shopService.update(shop);
    }

    
    @GetMapping("/of/type")
    public Result queryShopByType(
            @RequestParam("typeId") Integer typeId,
            @RequestParam(value = "current", defaultValue = "1") Integer current,
            @RequestParam(value = "x",required = false) Double x,
            @RequestParam(value = "y",required = false) Double y
    ) {
        return shopService.queryShopByType(typeId,current,x,y);
    }

    
    @GetMapping("/of/name")
    public Result queryShopByName(
            @RequestParam(value = "name", required = false) String name,
            @RequestParam(value = "current", defaultValue = "1") Integer current
    ) {
        if (current < 1) {
            return Result.fail("页码必须大于 0");
        }
        Page<Shop> page = shopService.query()
                .like(StrUtil.isNotBlank(name), "name", name)
                .orderByAsc("id")
                .page(new Page<>(current, SystemConstants.MAX_PAGE_SIZE, false));
        return Result.ok(page.getRecords());
    }
}
