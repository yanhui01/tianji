package com.tianji.exam.domain.po;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public  class ExamAnswer {
    private Long questionId; // 题目ID
    private String answer;   // 用户填写的答案 (如 "A" 或 "A,B")
    private Boolean correct; // 是否答对
    private Integer score;   // 这道题得了多少分
}
