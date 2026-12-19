package com.techflow.module.article;

import com.techflow.common.api.ErrorCode;
import com.techflow.common.exception.BizException;
import jakarta.validation.constraints.*;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class CategoryService {
    private final CategoryMapper categories;

    public CategoryService(CategoryMapper categories) { this.categories = categories; }

    public record Input(@NotBlank @Size(max=32) String name,
        @NotBlank @Pattern(regexp="[a-z0-9]+(?:-[a-z0-9]+)*") @Size(max=32) String slug, Integer sortOrder) {}
    public record Category(long id, String name, String slug, int sortOrder, long articleCount) {}

    public List<Category> list() { return categories.list().stream().map(this::view).toList(); }

    public Category create(Input input) {
        var row = new CategoryMapper.InsertRow();
        row.name = input.name();
        row.slug = input.slug();
        row.sortOrder = input.sortOrder() == null ? 0 : input.sortOrder();
        categories.insert(row);
        return view(categories.get(row.id));
    }

    public Category update(long id, Input input) {
        categories.update(id, input.name(), input.slug(), input.sortOrder() == null ? 0 : input.sortOrder());
        var row = categories.get(id);
        if (row == null) throw new BizException(ErrorCode.NOT_FOUND);
        return view(row);
    }

    private Category view(CategoryMapper.Row row) {
        return new Category(row.id(), row.name(), row.slug(), row.sortOrder(), row.articleCount());
    }
}
