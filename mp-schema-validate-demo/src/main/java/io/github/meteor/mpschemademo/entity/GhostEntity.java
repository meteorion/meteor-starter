package io.github.meteor.mpschemademo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 演示实体：库中不存在 t_ghost 表 → 触发「表不存在」。 */
@TableName("t_ghost")
public class GhostEntity {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }
}
