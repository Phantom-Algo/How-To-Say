package com.howtosay.business.modules.round.domain.value;

import com.howtosay.business.common.error.BusinessException;
import com.howtosay.business.common.error.ErrorCodeEnum;
import com.howtosay.business.common.utils.TextUtils;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import static com.howtosay.business.common.utils.TextUtils.requireLength;

public record Questionnaire(List<Section> sections) {
    public record Section(String key, String title) {
        public Section { title = TextUtils.trim(title); }
    }
    public record Entry(String key, String text) {
        public Entry {
            if (text != null && text.codePointCount(0, text.length()) <= 300 && TextUtils.trim(text).isEmpty()) text = "";
        }
        @Override public String toString() { return "Entry[redacted]"; }
    }

    public Questionnaire {
        if (sections == null || sections.isEmpty() || sections.size() > 10) {
            throw invalid("config.sections", "请设置 1–10 个问题");
        }
        sections = List.copyOf(sections);
        var keys = new HashSet<String>();
        var titles = new HashMap<String, Integer>();
        for (int i = 0; i < sections.size(); i++) {
            Section section = sections.get(i);
            String path = "config.sections[" + i + "].";
            requireLength(path + "key", section.key(), 1, 64);
            requireLength(path + "title", section.title(), 1, 20);
            if (!keys.add(section.key())) throw invalid(path + "key", "问题编号不能重复");
            Integer prior = titles.putIfAbsent(section.title(), i + 1);
            if (prior != null) throw invalid(path + "title", "与第 " + prior + " 个问题重名，请修改标题。");
        }
    }

    public void validateAnswer(List<Entry> entries) {
        var remaining = new HashSet<String>();
        sections.forEach(s -> remaining.add(s.key()));
        if (entries.size() != remaining.size()) throw invalid("entries", "请为每题提交一项，可留空");
        for (int i = 0; i < entries.size(); i++) {
            var entry = entries.get(i);
            if (!remaining.remove(entry.key())) throw invalid("entries[" + i + "].key", "题目不匹配");
            requireLength("entries[" + i + "].text", entry.text(), 0, 300);
        }
    }

    /** Caller supplies only the immediately preceding private copy for this membership. */
    public List<Entry> matchPrevious(Map<String, String> byPublishedTitle) {
        return sections.stream().filter(s -> byPublishedTitle.containsKey(s.title()))
                .map(s -> new Entry(s.key(), byPublishedTitle.get(s.title()))).toList();
    }

    private static BusinessException invalid(String path, String reason) {
        return new BusinessException(ErrorCodeEnum.INVALID_INPUT, path, reason);
    }
}
