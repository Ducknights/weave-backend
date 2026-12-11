package com.weave.user;

import com.weave.user.model.dto.RelationDto;
import com.weave.user.model.eunms.RelationType;
import com.weave.user.service.RelationService;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest
class RelationTest {

    @Resource
    private RelationService relationService;

    @Test
    void initRelationData() {
        int totalUsers = 100;
        for (RelationType type : RelationType.values()) {
            for (int i = 1; i <= totalUsers; i++) {
                long targetId = (i % totalUsers) + 1;
                RelationDto dto = new RelationDto((long) i, targetId, type);
                relationService.addRecord(dto);
            }
            System.out.println(type.getDesc() + " 关系数据初始化完成，共 " + totalUsers + " 条");
        }
    }
}
