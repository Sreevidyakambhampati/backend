package in.ashakiran.common;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;

/**
 * Generic REST collection matching the admin frontend's repository contract:
 * GET list, GET /{id}, POST, PUT /{id} (partial merge), DELETE /{id},
 * POST /bulk-delete {ids}, PATCH /bulk {ids, patch}, PUT /order {ids}.
 */
public abstract class CrudController<T extends BaseEntity> {
  protected final JpaRepository<T, String> repo;
  protected final ObjectMapper mapper;
  protected final Validator validator;
  private final Class<T> type;
  private final String prefix;
  private final String label;

  protected CrudController(JpaRepository<T, String> repo, ObjectMapper mapper, Validator validator, Class<T> type, String prefix, String label) {
    this.repo = repo;
    this.mapper = mapper;
    this.validator = validator;
    this.type = type;
    this.prefix = prefix;
    this.label = label;
  }

  /* ---------- permission & hook points ---------- */
  protected void checkRead() { /* any signed-in admin */ }
  protected void checkWrite() { CurrentUser.require("editContent"); }
  protected void checkDelete() { CurrentUser.require("deleteContent"); }
  protected List<T> sorted(List<T> all) { return all; }
  protected void beforeSave(T entity, boolean isNew) {}
  protected void afterSave(T entity, boolean isNew) {}
  /** Called by PUT /order; override in collections with an explicit order. */
  protected void applyOrder(T entity, int position) {}

  @GetMapping
  public List<T> list() {
    checkRead();
    return sorted(repo.findAll());
  }

  @GetMapping("/{id}")
  public T get(@PathVariable String id) {
    checkRead();
    return find(id);
  }

  @PostMapping
  @Transactional
  public ResponseEntity<T> create(@RequestBody JsonNode body) {
    checkWrite();
    T entity = read(body);
    entity.id = Ids.newId(prefix);
    beforeSave(entity, true);
    validate(entity);
    T saved = repo.save(entity);
    afterSave(saved, true);
    return ResponseEntity.status(HttpStatus.CREATED).body(saved);
  }

  @PutMapping("/{id}")
  @Transactional
  public T update(@PathVariable String id, @RequestBody JsonNode patch) {
    checkWrite();
    T entity = merge(find(id), patch);
    beforeSave(entity, false);
    validate(entity);
    T saved = repo.save(entity);
    afterSave(saved, false);
    return saved;
  }

  @DeleteMapping("/{id}")
  @Transactional
  public ResponseEntity<Void> delete(@PathVariable String id) {
    checkDelete();
    repo.delete(find(id));
    return ResponseEntity.noContent().build();
  }

  public record IdsBody(List<String> ids) {}
  public record BulkPatch(List<String> ids, JsonNode patch) {}

  @PostMapping("/bulk-delete")
  @Transactional
  public ResponseEntity<Void> bulkDelete(@RequestBody IdsBody body) {
    checkDelete();
    if (body.ids() != null) repo.deleteAllById(body.ids());
    return ResponseEntity.noContent().build();
  }

  @PatchMapping("/bulk")
  @Transactional
  public ResponseEntity<Void> bulkUpdate(@RequestBody BulkPatch body) {
    checkWrite();
    if (body.ids() == null || body.patch() == null) throw ApiException.badRequest("ids and patch are required.");
    for (T e : repo.findAllById(body.ids())) {
      merge(e, body.patch());
      beforeSave(e, false);
      validate(e);
      repo.save(e);
    }
    return ResponseEntity.noContent().build();
  }

  @PutMapping("/order")
  @Transactional
  public ResponseEntity<Void> order(@RequestBody IdsBody body) {
    checkWrite();
    if (body.ids() == null) throw ApiException.badRequest("ids are required.");
    for (int i = 0; i < body.ids().size(); i++) {
      T e = find(body.ids().get(i));
      applyOrder(e, i + 1);
      repo.save(e);
    }
    return ResponseEntity.noContent().build();
  }

  /* ---------- helpers ---------- */
  protected T find(String id) {
    return repo.findById(id).orElseThrow(() -> ApiException.notFound(label));
  }

  protected T read(JsonNode body) {
    try {
      return mapper.treeToValue(body, type);
    } catch (IOException e) {
      throw ApiException.badRequest("The request could not be read. Check the values and try again.");
    }
  }

  protected T merge(T entity, JsonNode patch) {
    try {
      return mapper.readerForUpdating(entity).readValue(patch);
    } catch (IOException e) {
      throw ApiException.badRequest("The request could not be read. Check the values and try again.");
    }
  }

  protected void validate(T entity) {
    Set<ConstraintViolation<T>> v = validator.validate(entity);
    if (!v.isEmpty()) {
      Map<String, String> f = new LinkedHashMap<>();
      v.forEach((c) -> f.putIfAbsent(c.getPropertyPath().toString(), c.getMessage()));
      throw new ApiException(HttpStatus.BAD_REQUEST, "Please check the highlighted fields.", f);
    }
  }
}
