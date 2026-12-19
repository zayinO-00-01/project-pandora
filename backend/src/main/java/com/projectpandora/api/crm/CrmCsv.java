package com.projectpandora.api.crm;

import static com.projectpandora.api.crm.CrmStore.bad;
import java.util.ArrayList;
import java.util.List;

final class CrmCsv {
    static final List<String> HEADER = List.of("source", "memberNumber", "orderNumber", "product", "status",
        "amount", "refundAmount", "paidOn", "refundedOn", "name", "phone", "ownerId");
    static final List<String> MALL_HEADER = List.of("source", "memberNumber", "orderNumber", "product", "status",
        "amount", "refundAmount", "paidOn", "refundedOn", "name", "phone", "ownerId",
        "orderAmount", "productDescription", "orderedAt", "membershipExpiresOn");

    private CrmCsv() {}

    static List<List<String>> read(String csv) {
        if (csv == null || csv.isBlank() || csv.length() > 1_000_000) throw bad("订单导入内容过大或为空");
        if (csv.charAt(0) == '\uFEFF') csv = csv.substring(1);
        List<List<String>> rows = new ArrayList<>();
        List<String> line = new ArrayList<>();
        var field = new StringBuilder();
        boolean quoted = false, closed = false;
        for (int i = 0; i <= csv.length(); i++) {
            char ch = i == csv.length() ? '\n' : csv.charAt(i);
            if (quoted) {
                if (ch != '"') field.append(ch);
                else if (i + 1 < csv.length() && csv.charAt(i + 1) == '"') { field.append('"'); i++; }
                else { quoted = false; closed = true; }
            } else if (ch == ',' || ch == '\r' || ch == '\n') {
                line.add(field.toString().strip());
                field.setLength(0);
                closed = false;
                if (ch != ',') {
                    if (line.size() > 1 || !line.get(0).isEmpty()) rows.add(line);
                    line = new ArrayList<>();
                    if (ch == '\r' && i + 1 < csv.length() && csv.charAt(i + 1) == '\n') i++;
                }
                if (rows.size() > 1001 || line.size() > MALL_HEADER.size()) throw bad("订单行数或列数超过上限");
            } else if (ch == '"' && !closed && field.isEmpty()) quoted = true;
            else if (ch == '"' || closed) throw bad("CSV 引号格式不正确");
            else field.append(ch);
        }
        if (quoted || rows.size() < 2) throw bad("请选择包含订单的有效文件");
        var expanded = new ArrayList<>(MALL_HEADER);
        expanded.add("cashbackAmount");
        boolean mall = rows.get(0).equals(MALL_HEADER) || rows.get(0).equals(expanded);
        if (!mall && !rows.get(0).equals(HEADER)) throw bad("请使用商城订单模板");
        if (!mall && (rows.size() > 201 || csv.length() > 128_000 || rows.stream().anyMatch(row -> row.size() > HEADER.size())))
            throw bad("CSV 最多 200 条，每条最多 12 列，大小不超过 128 KB");
        if (mall && rows.stream().anyMatch(row -> row.size() != rows.get(0).size())) throw bad("订单列数不正确");
        return rows.subList(1, rows.size());
    }
}
