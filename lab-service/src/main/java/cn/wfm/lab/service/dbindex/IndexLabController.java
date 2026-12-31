package cn.wfm.lab.service.dbindex;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import cn.wfm.lab.service.config.InstanceInfo;

@RestController
@RequestMapping("/api/db/index")
public class IndexLabController {

    private final IndexLabService indexLabService;
    private final InstanceInfo instanceInfo;

    public IndexLabController(IndexLabService indexLabService, InstanceInfo instanceInfo) {
        this.indexLabService = indexLabService;
        this.instanceInfo = instanceInfo;
    }

    @GetMapping("/cases")
    public Map<String, Object> cases() {
        List<Map<String, Object>> cases = indexLabService.cases();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("cases", cases);
        body.put("totalRows", IndexSeedService.TOTAL_ROWS);
        body.put("instancePort", instanceInfo.port());
        return body;
    }

    @PostMapping("/explain")
    public Map<String, Object> explain(@RequestBody Map<String, Object> request) {
        String caseKey = String.valueOf(request.getOrDefault("caseKey", ""));
        Map<String, Object> params = new LinkedHashMap<>(request);
        params.remove("caseKey");
        return indexLabService.explain(caseKey, params);
    }
}
