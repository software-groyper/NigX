package app.morphe.extension.newx.timeline;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Set;

import org.junit.Test;

public final class HideElonMuskTest {
    private enum Timeline { FOR_YOU, FOLLOWING, EXPLORE_FOR_YOU, CONVERSATION }

    private record Post(String authorId) {}
    private static final Object AD = new Object();

    private static final TimelineModelAccess MODEL_ACCESS = new TimelineModelAccess() {
        @Override boolean isRtbImageAd(Object item) { return item == AD; }
        @Override boolean isPost(Object item) { return item instanceof Post; }
        @Override String getPostAuthorId(Object item) { return ((Post) item).authorId(); }
    };

    @Test
    public void onlyForYouHomeTimelineQualifies() {
        assertTrue(NewXTimelineFilter.isForYou(Timeline.FOR_YOU));
        assertFalse(NewXTimelineFilter.isForYou(Timeline.FOLLOWING));
        assertFalse(NewXTimelineFilter.isForYou(Timeline.EXPLORE_FOR_YOU));
        assertFalse(NewXTimelineFilter.isForYou(Timeline.CONVERSATION));
        assertFalse(NewXTimelineFilter.isForYou("FOR_YOU"));
        assertFalse(NewXTimelineFilter.isForYou(null));
    }

    @Test
    public void filtersOnlyTheFixedAuthorAndDoesNotReuseResultsInFollowing() {
        var elon = new Post("44196397");
        var other = new Post("441963970");
        var unknown = new Post(null);
        var items = List.of(elon, other, unknown, AD);
        var organic = List.of(elon, other, unknown);
        var memo = new NewXTimelineFilter.ResultMemo();

        assertEquals(List.of(other, unknown), filter(items, memo, Timeline.FOR_YOU, true));
        assertEquals(organic, filter(items, memo, Timeline.FOLLOWING, true));
        assertEquals(organic, filter(items, memo, Timeline.FOR_YOU, false));
        assertEquals(List.of(other, unknown), filter(items, memo, Timeline.FOR_YOU, true));
    }

    private static Object filter(List<Object> items, NewXTimelineFilter.ResultMemo memo,
                                 Timeline timeline, boolean enabled) {
        return NewXTimelineFilter.filterTimelineItems(
                items, true, false, null, Set.of(), false, false, Set.of(), Set.of(),
                false, false, MODEL_ACCESS, memo, enabled && NewXTimelineFilter.isForYou(timeline), Set.of()
        );
    }
}
