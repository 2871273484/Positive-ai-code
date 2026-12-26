package com.xr.positiveaicode.ai;

import com.xr.positiveaicode.ai.model.HtmlCodeResult;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
@SpringBootTest
class AiCodeGeneratorServiceTest {

    @Resource
    private AiCodeGeneratorService aiCodeGeneratorService;

//    @Test
//    void testChatMemory() {
//        HtmlCodeResult result = aiCodeGeneratorService.generateHtmlCode(1, "做个计算器工具网站，总代码量不超过 20 行");
//        Assertions.assertNotNull(result);
//        result = aiCodeGeneratorService.generateHtmlCode(1, "不要生成网站，告诉我你刚刚做了什么？");
//        Assertions.assertNotNull(result);
//        result = aiCodeGeneratorService.generateHtmlCode(2, "做个计算器的具网站，总代码量不超过 20 行");
//        Assertions.assertNotNull(result);
//        result = aiCodeGeneratorService.generateHtmlCode(2, "不要生成网站，告诉我你刚刚做了什么？");
//        Assertions.assertNotNull(result);
//    }
    @Test
    void testGenerateHtmlCode() {
        // 容器，里面有重复数字
        ArrayList<Integer> list = new ArrayList<>();
        list.add(1);
        list.add(2);
        list.add(1);
        list.add(3);
        list.add(2);
        list.add(1);
        list.add(4);

        // hashmap 用来存【元素:次数】
        Map<Integer, Integer> map = new HashMap<>();

        // 遍历每一个元素
        for (Integer num : list) {
            if (map.containsKey(num)) {
                // 存在，次数+1
                map.put(num, map.get(num) + 1);
            } else {
                // 不存在，初次出现，次数=1
                map.put(num, 1);
            }
        }
        // 遍历map，输出元素和次数
        map.forEach((key, value) -> {
            System.out.println("元素：" + key + "，出现次数：" + value);
        });
        // 遍历map，输出元素和次数
        for (Map.Entry<Integer, Integer> entry : map.entrySet()) {
            System.out.println("元素：" + entry.getKey() + "，出现次数：" + entry.getValue());
        }
    }
}