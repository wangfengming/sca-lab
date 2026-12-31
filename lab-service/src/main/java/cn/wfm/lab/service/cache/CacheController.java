package cn.wfm.lab.service.cache;

import cn.wfm.lab.service.cache.CacheDtos.CacheEvictResponse;
import cn.wfm.lab.service.cache.CacheDtos.CacheItemResponse;
import cn.wfm.lab.service.cache.CacheDtos.CacheItemUpdateRequest;
import cn.wfm.lab.service.cache.CacheDtos.CacheItemUpdateResponse;
import cn.wfm.lab.service.cache.CacheDtos.CacheItemsResponse;
import cn.wfm.lab.service.cache.CacheDtos.CacheStatsResponse;
import cn.wfm.lab.service.cache.CacheDtos.HotKeyRequest;
import cn.wfm.lab.service.cache.CacheDtos.HotKeyResponse;
import cn.wfm.lab.service.config.InstanceInfo;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/cache")
public class CacheController {

    private final ItemCacheService itemCacheService;
    private final HotKeyService hotKeyService;
    private final CacheStats stats;
    private final InstanceInfo instanceInfo;

    public CacheController(
            ItemCacheService itemCacheService,
            HotKeyService hotKeyService,
            CacheStats stats,
            InstanceInfo instanceInfo) {
        this.itemCacheService = itemCacheService;
        this.hotKeyService = hotKeyService;
        this.stats = stats;
        this.instanceInfo = instanceInfo;
    }

    @GetMapping("/items")
    public CacheItemsResponse items() {
        return CacheItemsResponse.builder()
                .items(itemCacheService.listItems())
                .instancePort(instanceInfo.port())
                .build();
    }

    @GetMapping("/item/{id}")
    public CacheItemResponse item(
            @PathVariable long id, @RequestParam(defaultValue = "true") boolean useCache) {
        return itemCacheService.getItem(id, useCache);
    }

    @PutMapping("/item/{id}")
    public CacheItemUpdateResponse updateItem(
            @PathVariable long id, @RequestBody CacheItemUpdateRequest request) {
        return itemCacheService.updateItem(id, request);
    }

    @DeleteMapping("/item/{id}")
    public CacheEvictResponse evict(@PathVariable long id) {
        return itemCacheService.evict(id);
    }

    @GetMapping("/stats")
    public CacheStatsResponse stats() {
        return itemCacheService.statsView();
    }

    @PostMapping("/stats/reset")
    public CacheStatsResponse resetStats() {
        stats.reset();
        return itemCacheService.statsView().withReset();
    }

    @PostMapping("/hot")
    public HotKeyResponse hot(@RequestBody HotKeyRequest request) {
        return hotKeyService.hotDemo(request);
    }
}
