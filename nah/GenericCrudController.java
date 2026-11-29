package com.example.crud.generic;

import jakarta.persistence.Column;
import jakarta.persistence.EntityManager;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.metamodel.EntityType;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * ONE controller = full CRUD for EVERY @Entity (nothing domain-specific lives here).
 *
 *  READ    GET    /api/meta                       field descriptions of all entities (the web page builds itself from it)
 *          GET    /api/{entity}                   all records
 *          GET    /api/{entity}/{id}              one record
 *          GET    /api/{entity}/search?q=&field=  search (any visible field, or only 'field')
 *  CREATE  POST   /api/{entity}                   one record
 *          POST   /api/{entity}/bulk              many records  (body = JSON array, all-or-nothing)
 *  UPDATE  PUT    /api/{entity}/{id}              one record (only the fields sent are changed)
 *          PUT    /api/{entity}/bulk              selected records  body {"ids":[..],"values":{..}}
 *          PUT    /api/{entity}/all               every record      body {..values..}
 *  DELETE  DELETE /api/{entity}/{id}              one record
 *          DELETE /api/{entity}/bulk?ids=a,b,c    selected records
 *          DELETE /api/{entity}/all?confirm=true  every record
 *
 * Domain rules are declared on the ENTITY: @Hidden, @ReadOnly, @Range, @Column(nullable=false), implements Derived.
 */
@RestController
@RequestMapping("/api")
public class GenericCrudController {

    // ===== rule markers used on ENTITY fields (nested here, so the whole app is just 3 Java files) =====
    /** accepted as input, never returned / shown / searched (e.g. CIE and SEE marks) */
    @Retention(RetentionPolicy.RUNTIME) @Target(ElementType.FIELD)
    public @interface Hidden { }

    /** shown but never typed: calculated (e.g. overall marks) */
    @Retention(RetentionPolicy.RUNTIME) @Target(ElementType.FIELD)
    public @interface ReadOnly { }

    /** numeric limits enforced on every create / update */
    @Retention(RetentionPolicy.RUNTIME) @Target(ElementType.FIELD)
    public @interface Range { double min(); double max(); }

    /** entity implements this -> calculate() runs after every create/update, before validation and saving */
    public interface Derived { void calculate(); }
    // ===========================================================================================

    @PersistenceContext
    private EntityManager em;

    // ================================================================ METADATA
    @GetMapping("/meta")
    public List<Map<String, Object>> meta() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (EntityType<?> et : em.getMetamodel().getEntities()) {
            Class<?> c = et.getJavaType();
            List<Map<String, Object>> fields = new ArrayList<>();
            for (Field f : fieldsOf(c)) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("name", f.getName());
                m.put("inputType", inputType(f.getType()));
                m.put("pk", f.isAnnotationPresent(Id.class));
                m.put("generated", f.isAnnotationPresent(GeneratedValue.class));
                m.put("hidden", f.isAnnotationPresent(Hidden.class));
                m.put("readOnly", f.isAnnotationPresent(ReadOnly.class));
                m.put("required", isRequired(f));
                Range r = f.getAnnotation(Range.class);
                if (r != null) {
                    m.put("min", r.min());
                    m.put("max", r.max());
                }
                fields.add(m);
            }
            Map<String, Object> e = new LinkedHashMap<>();
            e.put("entity", et.getName());
            e.put("fields", fields);
            out.add(e);
        }
        return out;
    }

    // ================================================================ READ
    @GetMapping("/{entity}")
    @Transactional(readOnly = true)
    public List<Map<String, Object>> all(@PathVariable String entity) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object r : rows(find(entity))) out.add(toMap(r));
        return out;
    }

    @GetMapping("/{entity}/search")
    @Transactional(readOnly = true)
    public List<Map<String, Object>> search(@PathVariable String entity,
                                            @RequestParam(name = "q", defaultValue = "") String q,
                                            @RequestParam(name = "field", defaultValue = "") String field) {
        String needle = q.trim().toLowerCase();
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object r : rows(find(entity))) {
            Map<String, Object> m = toMap(r);              // hidden fields are never searched or returned
            if (needle.isEmpty() || matches(m, needle, field)) out.add(m);
        }
        return out;
    }

    @GetMapping("/{entity}/{id}")
    @Transactional(readOnly = true)
    public Map<String, Object> one(@PathVariable String entity, @PathVariable String id) {
        Class<?> c = find(entity).getJavaType();
        return toMap(existing(c, id));
    }

    // ================================================================ CREATE
    @PostMapping("/{entity}")
    @Transactional
    public Map<String, Object> create(@PathVariable String entity, @RequestBody Map<String, Object> body) {
        Map<String, Object> saved = createOne(find(entity).getJavaType(), body);
        em.flush();
        return saved;
    }

    @PostMapping("/{entity}/bulk")
    @Transactional
    public Map<String, Object> createMany(@PathVariable String entity, @RequestBody List<Map<String, Object>> bodies) {
        if (bodies == null || bodies.isEmpty()) throw bad("Send a non-empty JSON array of records");
        Class<?> c = find(entity).getJavaType();
        List<Map<String, Object>> saved = new ArrayList<>();
        for (Map<String, Object> b : bodies) saved.add(createOne(c, b));   // any failure rolls back the whole batch
        em.flush();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("created", saved.size());
        out.put("records", saved);
        return out;
    }

    // ================================================================ UPDATE
    @PutMapping("/{entity}/{id}")
    @Transactional
    public Map<String, Object> update(@PathVariable String entity, @PathVariable String id,
                                      @RequestBody Map<String, Object> body) {
        Class<?> c = find(entity).getJavaType();
        Object obj = existing(c, id);
        applyValues(obj, c, body);
        em.flush();
        return toMap(obj);
    }

    @PutMapping("/{entity}/bulk")
    @Transactional
    @SuppressWarnings("unchecked")
    public Map<String, Object> updateSelected(@PathVariable String entity, @RequestBody Map<String, Object> body) {
        Class<?> c = find(entity).getJavaType();
        if (!(body.get("ids") instanceof List<?> ids) || ids.isEmpty()) throw bad("'ids' must be a non-empty list");
        if (!(body.get("values") instanceof Map<?, ?> values) || values.isEmpty()) throw bad("'values' must not be empty");
        for (Object id : ids) applyValues(existing(c, String.valueOf(id)), c, (Map<String, Object>) values);
        em.flush();
        return message("Updated " + ids.size() + " record(s)");
    }

    @PutMapping("/{entity}/all")
    @Transactional
    public Map<String, Object> updateAll(@PathVariable String entity, @RequestBody Map<String, Object> values) {
        if (values == null || values.isEmpty()) throw bad("Send the field values to apply to every record");
        EntityType<?> et = find(entity);
        List<?> rows = rows(et);
        for (Object r : rows) applyValues(r, et.getJavaType(), values);
        em.flush();
        return message("Updated " + rows.size() + " record(s)");
    }

    // ================================================================ DELETE
    @DeleteMapping("/{entity}/{id}")
    @Transactional
    public Map<String, Object> delete(@PathVariable String entity, @PathVariable String id) {
        em.remove(existing(find(entity).getJavaType(), id));
        em.flush();
        return message("Deleted " + id);
    }

    @DeleteMapping("/{entity}/bulk")
    @Transactional
    public Map<String, Object> deleteSelected(@PathVariable String entity, @RequestParam(name = "ids") String ids) {
        Class<?> c = find(entity).getJavaType();
        int n = 0;
        for (String id : ids.split(",")) {
            if (id.isBlank()) continue;
            em.remove(existing(c, id.trim()));
            n++;
        }
        em.flush();
        return message("Deleted " + n + " record(s)");
    }

    @DeleteMapping("/{entity}/all")
    @Transactional
    public Map<String, Object> deleteAll(@PathVariable String entity,
                                         @RequestParam(name = "confirm", defaultValue = "false") boolean confirm) {
        if (!confirm) throw bad("Deleting everything needs ?confirm=true");
        List<?> rows = rows(find(entity));
        for (Object r : rows) em.remove(r);
        em.flush();
        return message("Deleted " + rows.size() + " record(s)");
    }

    // ================================================================ core helpers
    private Map<String, Object> createOne(Class<?> c, Map<String, Object> body) {
        Object obj = newInstance(c);
        populate(obj, c, body, null);
        derive(obj);
        validate(obj, c);
        Object id = get(idField(c), obj);
        if (id != null && em.find(c, id) != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Record with id " + id + " already exists");
        }
        return toMap(em.merge(obj));
    }

    private void applyValues(Object obj, Class<?> c, Map<String, Object> values) {
        populate(obj, c, values, idField(c));     // only the fields present are changed; the id is never changed
        derive(obj);                              // recalculate derived values (e.g. overall marks)
        validate(obj, c);
    }

    private static void derive(Object obj) {
        if (obj instanceof Derived d) d.calculate();
    }

    private static void validate(Object obj, Class<?> c) {
        for (Field f : fieldsOf(c)) {
            Object v = get(f, obj);
            boolean blank = v == null || (v instanceof String s && s.isBlank());
            if (blank && isRequired(f)) throw bad(f.getName() + " is required");
            Range r = f.getAnnotation(Range.class);
            if (r != null && v instanceof Number n && (n.doubleValue() < r.min() || n.doubleValue() > r.max())) {
                throw bad(f.getName() + " must be between " + r.min() + " and " + r.max());
            }
        }
    }

    private static boolean isRequired(Field f) {
        if (f.isAnnotationPresent(GeneratedValue.class) || f.isAnnotationPresent(ReadOnly.class)) return false;
        if (f.isAnnotationPresent(Id.class)) return true;
        Column col = f.getAnnotation(Column.class);
        return col != null && !col.nullable();
    }

    private EntityType<?> find(String name) {
        for (EntityType<?> et : em.getMetamodel().getEntities()) {
            if (et.getName().equalsIgnoreCase(name)) return et;
        }
        throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown entity: " + name);
    }

    private List<?> rows(EntityType<?> et) {
        return em.createQuery("select e from " + et.getName() + " e", et.getJavaType()).getResultList();
    }

    private Object existing(Class<?> c, String id) {
        Object found = em.find(c, convert(id, idField(c).getType()));
        if (found == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Not found: " + id);
        return found;
    }

    private static boolean matches(Map<String, Object> m, String needle, String field) {
        if (!field.isBlank()) {
            Object v = m.get(field);
            return v != null && v.toString().toLowerCase().contains(needle);
        }
        for (Object v : m.values()) {
            if (v != null && v.toString().toLowerCase().contains(needle)) return true;
        }
        return false;
    }

    private static ResponseStatusException bad(String msg) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, msg);
    }

    private static Map<String, Object> message(String text) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("message", text);
        return m;
    }

    // ================================================================ reflection helpers
    /** simple columns only: no static/transient fields, no relations (@OneToMany etc. are not supported) */
    private static List<Field> fieldsOf(Class<?> c) {
        List<Field> list = new ArrayList<>();
        for (Field f : c.getDeclaredFields()) {
            int mod = f.getModifiers();
            if (Modifier.isStatic(mod) || Modifier.isTransient(mod) || f.isSynthetic()) continue;
            if (f.isAnnotationPresent(jakarta.persistence.Transient.class)) continue;
            if (Collection.class.isAssignableFrom(f.getType())) continue;
            if (f.getType().isAnnotationPresent(jakarta.persistence.Entity.class)) continue;
            f.setAccessible(true);
            list.add(f);
        }
        return list;
    }

    private static Field idField(Class<?> c) {
        for (Field f : fieldsOf(c)) {
            if (f.isAnnotationPresent(Id.class)) return f;
        }
        throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Entity " + c.getSimpleName() + " has no @Id field");
    }

    private static Object newInstance(Class<?> c) {
        try {
            var ctor = c.getDeclaredConstructor();
            ctor.setAccessible(true);
            return ctor.newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Entity " + c.getSimpleName() + " needs a no-argument constructor", e);
        }
    }

    private static Object get(Field f, Object obj) {
        try {
            return f.get(obj);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void set(Field f, Object obj, Object value) {
        if (value == null && f.getType().isPrimitive()) return;
        try {
            f.set(obj, value);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    /** copies the JSON values onto the entity; skips generated ids, calculated (@ReadOnly) fields and absent keys */
    private static void populate(Object obj, Class<?> c, Map<String, Object> body, Field skip) {
        for (Field f : fieldsOf(c)) {
            if (f.equals(skip) || f.isAnnotationPresent(ReadOnly.class) || f.isAnnotationPresent(GeneratedValue.class)) continue;
            if (!body.containsKey(f.getName())) continue;
            set(f, obj, convert(body.get(f.getName()), f.getType()));
        }
    }

    /** what the outside world sees: every field except @Hidden ones */
    private static Map<String, Object> toMap(Object obj) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (Field f : fieldsOf(obj.getClass())) {
            if (f.isAnnotationPresent(Hidden.class)) continue;
            m.put(f.getName(), get(f, obj));
        }
        return m;
    }

    private static String inputType(Class<?> t) {
        if (t == Integer.class || t == int.class || t == Long.class || t == long.class || t == Short.class
                || t == short.class || t == Double.class || t == double.class || t == Float.class
                || t == float.class || t == BigDecimal.class || t == BigInteger.class) return "number";
        if (t == Boolean.class || t == boolean.class) return "checkbox";
        if (t == LocalDate.class) return "date";
        if (t == LocalDateTime.class) return "datetime-local";
        if (t == LocalTime.class) return "time";
        return "text";
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object enumValue(Class<?> t, String s) {
        return Enum.valueOf((Class) t, s);
    }

    private static Object convert(Object v, Class<?> t) {
        if (v == null) return null;
        String s = v.toString().trim();
        if (s.isEmpty() && t != String.class) return null;
        try {
            if (t == String.class) return v.toString();
            if (t == Integer.class || t == int.class) return Integer.valueOf(s);
            if (t == Long.class || t == long.class) return Long.valueOf(s);
            if (t == Short.class || t == short.class) return Short.valueOf(s);
            if (t == Double.class || t == double.class) return Double.valueOf(s);
            if (t == Float.class || t == float.class) return Float.valueOf(s);
            if (t == BigDecimal.class) return new BigDecimal(s);
            if (t == BigInteger.class) return new BigInteger(s);
            if (t == Boolean.class || t == boolean.class) return Boolean.valueOf(s);
            if (t == LocalDate.class) return LocalDate.parse(s);
            if (t == LocalDateTime.class) return LocalDateTime.parse(s);
            if (t == LocalTime.class) return LocalTime.parse(s);
            if (t.isEnum()) return enumValue(t, s);
        } catch (RuntimeException e) {
            throw bad("Bad value '" + s + "' for " + t.getSimpleName());
        }
        throw bad("Unsupported field type " + t.getName());
    }
}

src/main/java/com/example/crud/generic/GenericCrudController.java
