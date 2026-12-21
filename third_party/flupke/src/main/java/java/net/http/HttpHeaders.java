/*
 * NameDrop patch (LGPL-3.0): a stand-in for java.net.http.HttpHeaders, which Android doesn't have
 * (it is part of the desktop JDK's java.net.http module). Flupke's server uses it for request and
 * response headers. Written for this project from the public API; only the parts Flupke uses.
 *
 * This file is part of the modified Flupke in this folder and is licensed under the GNU Lesser
 * General Public License v3 (see COPYING.LESSER), like the rest of it.
 */
package java.net.http;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.TreeMap;
import java.util.function.BiPredicate;

public final class HttpHeaders {

    private final Map<String, List<String>> headers;

    private HttpHeaders(Map<String, List<String>> headers) {
        this.headers = headers;
    }

    /** Headers from a map, keeping only the name/value pairs that [filter] accepts. Names are case-insensitive. */
    public static HttpHeaders of(Map<String, List<String>> headerMap, BiPredicate<String, String> filter) {
        Objects.requireNonNull(headerMap);
        Objects.requireNonNull(filter);
        TreeMap<String, List<String>> result = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (Map.Entry<String, List<String>> e : headerMap.entrySet()) {
            String name = Objects.requireNonNull(e.getKey()).trim();
            if (name.isEmpty()) {
                throw new IllegalArgumentException("empty header name");
            }
            List<String> values = new ArrayList<>();
            for (String v : e.getValue()) {
                String value = Objects.requireNonNull(v).trim();
                if (filter.test(name, value)) {
                    values.add(value);
                }
            }
            if (!values.isEmpty()) {
                result.computeIfAbsent(name, k -> new ArrayList<>()).addAll(values);
            }
        }
        result.replaceAll((k, v) -> Collections.unmodifiableList(v));
        return new HttpHeaders(Collections.unmodifiableMap(result));
    }

    public Map<String, List<String>> map() {
        return headers;
    }

    public List<String> allValues(String name) {
        List<String> values = headers.get(name);
        return values != null ? values : List.of();
    }

    public Optional<String> firstValue(String name) {
        return allValues(name).stream().findFirst();
    }

    public OptionalLong firstValueAsLong(String name) {
        return firstValue(name).map(v -> OptionalLong.of(Long.parseLong(v))).orElse(OptionalLong.empty());
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof HttpHeaders && headers.equals(((HttpHeaders) o).headers);
    }

    @Override
    public int hashCode() {
        return headers.hashCode();
    }

    @Override
    public String toString() {
        return "HttpHeaders " + headers;
    }
}
