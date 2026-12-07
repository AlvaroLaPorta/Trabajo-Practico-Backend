package ar.edu.debates.debate.feature.categories.service;

import ar.edu.debates.debate.feature.categories.dto.CategoryResponse;
import ar.edu.debates.debate.feature.categories.dto.CategoryRequest;
import ar.edu.debates.debate.feature.categories.domain.Category;
import ar.edu.debates.debate.feature.categories.repository.CategoryRepository;
import ar.edu.debates.debate.shared.exception.DebateNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class CategoryService {
    private final CategoryRepository categories;

    public CategoryService(CategoryRepository categories) {
        this.categories = categories;
    }

    public List<CategoryResponse> list() {
        return categories.findAllByActiveTrueOrderByNameAsc().stream()
                .map(category -> new CategoryResponse(category.getId(), category.getName(), category.getDescription()))
                .toList();
    }

    @Transactional
    public CategoryResponse create(CategoryRequest request) {
        Category category = new Category(request.name().trim(), request.description());
        category.setActive(request.active());
        return response(categories.save(category));
    }

    @Transactional
    public CategoryResponse update(Long id, CategoryRequest request) {
        Category category = categories.findById(id)
                .orElseThrow(() -> new DebateNotFoundException("No existe la categoría solicitada"));
        category.setName(request.name().trim());
        category.setDescription(request.description());
        category.setActive(request.active());
        return response(category);
    }

    private static CategoryResponse response(Category category) {
        return new CategoryResponse(category.getId(), category.getName(), category.getDescription());
    }
}
