package cn.wfm.lab.service.cache;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import cn.wfm.lab.service.config.InstanceInfo;

@RestController
@RequestMapping("/api/cache")
public class CacheController {

    private final ItemCacheService itemCacheService;
    private final HotKeyService hotKeyService;
    private final CacheStats stats;
    private final InstanceInfo instanceInfo;

    public CacheController(ItemCacheService itemCacheService, HotKeyService hotKeyService, CacheStats stats,
                           InstanceInfo instanceInfo) {
        this.itemCacheService = itemCacheService;
        this.hotKeyService = hotKeyService;
        this.stats = stats;
        this.instanceInfo = instanceInfo;
    }

    @GetMapping("/items")
    public Map<String, Object> items() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("items", itemCacheService.listItems());
        body.put("instancePort", instanceInfo.port());
        return body;
    }

    @GetMapping("/item/{id}")
    public Map<String, Object> item(@PathVariable long id,
                                    @RequestParam(defaultValue = "true") boolean useCache) {
        return itemCacheService.getItem(id, useCache);
    }

    @PutMapping("/item/{id}")
    public Map<String, Object> updateItem(@PathVariable long id, @RequestBody Map<String, Object> request) {
        return itemCacheService.updateItem(id, request);
    }

    @DeleteMapping("/item/{id}")
    public Map<String, Object> evict(@PathVariable long id) {
        return itemCacheService.evict(id);
    }

    @GetMapping("/stats")
    public Map<String, Object> stats() {
        return itemCacheService.statsView();
    }

    @PostMapping("/stats/reset")
    public Map<String, Object> resetStats() {
        stats.reset();
        Map<String, Object> body = new LinkedHashMap<>(itemCacheService.statsView());
        body.put("reset", true);
        return body;
    }

    @PostMapping("/hot")
    public Map<String, Object> hot(@RequestBody Map<String, Object> request) {
        return hotKeyService.hotDemo(request);
    }
}
