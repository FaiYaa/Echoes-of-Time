package com.echoes.common.validation;

/**
 * 校验分组。
 *
 * <p>同一个 DTO 在新增与修改场景下校验规则往往不同（例如新增时 id 必须为空、
 * 修改时 id 必填）。用法：
 * <pre>
 * &#64;Data
 * &#64;NoArgsConstructor
 * &#64;AllArgsConstructor
 * public class AlbumForm {
 *     &#64;Null(groups = Create.class)
 *     &#64;NotNull(groups = Update.class)
 *     private Long id;
 *
 *     &#64;NotBlank
 *     private String name;
 * }
 *
 * &#64;PostMapping
 * void create(&#64;Validated(Create.class) &#64;RequestBody AlbumForm form) { ... }
 * </pre>
 *
 * <p>注意：使用分组时 Controller 上要用 {@code @Validated} 而不是 {@code @Valid}。
 */
public final class ValidationGroups {

    private ValidationGroups() {
    }

    /** 新增场景。 */
    public interface Create {
    }

    /** 修改场景。 */
    public interface Update {
    }
}
