package com.dev.api.common.adapter.persistence;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SearchFunctionsTest {

    @Test
    void terms_keep_only_words_so_no_search_operator_gets_through() {
        String text = "Été  -montagne* (a|b) & \"c\":";
        assertThat(SearchFunctions.terms(text, SearchFunctions.Style.MYSQL)).isEqualTo("+été* +montagne* +a* +b* +c*");
        assertThat(SearchFunctions.terms(text, SearchFunctions.Style.POSTGRESQL)).isEqualTo("été:* & montagne:* & a:* & b:* & c:*");
        assertThat(SearchFunctions.terms(" *&| ", SearchFunctions.Style.POSTGRESQL)).isNull();
    }
}
