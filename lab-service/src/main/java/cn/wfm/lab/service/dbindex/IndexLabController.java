package cn.wfm.lab.service.dbindex;

import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import cn.wfm.lab.service.config.InstanceInfo;
import cn.wfm.lab.service.dbindex.IndexDtos.IndexCasesResponse;
import cn.wfm.lab.service.dbindex.IndexDtos.IndexCaseView;
import cn.wfm.lab.service.dbindex.IndexDtos.IndexExplainRequest;
import cn.wfm.lab.service.dbindex.IndexDtos.IndexExplainResponse;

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
    public IndexCasesResponse cases() {
        List<IndexCaseView> cases = indexLabService.cases();
        return IndexCasesResponse.builder()
                .cases(cases)
                .totalRows(IndexSeedService.TOTAL_ROWS)
                .instancePort(instanceInfo.port())
                .build();
    }

    @PostMapping("/explain")
    public IndexExplainResponse explain(@RequestBody IndexExplainRequest request) {
        return indexLabService.explain(request);
    }
}
