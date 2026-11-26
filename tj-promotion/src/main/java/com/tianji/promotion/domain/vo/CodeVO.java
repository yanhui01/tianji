package com.tianji.promotion.domain.vo;

import io.swagger.annotations.ApiModel;
import io.swagger.annotations.ApiModelProperty;
import lombok.Data;

import javax.validation.constraints.NotNull;

@Data
@ApiModel("兑换码信息")
public class CodeVO {
    @NotNull
    private Long id;
    @NotNull
    private String  code;

}
