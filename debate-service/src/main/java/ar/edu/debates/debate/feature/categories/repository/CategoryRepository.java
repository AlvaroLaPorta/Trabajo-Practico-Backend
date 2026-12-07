package ar.edu.debates.debate.feature.categories.repository;

import ar.edu.debates.debate.feature.categories.domain.Category;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CategoryRepository extends JpaRepository<Category, Long> {
    java.util.List<Category> findAllByActiveTrueOrderByNameAsc();
}
