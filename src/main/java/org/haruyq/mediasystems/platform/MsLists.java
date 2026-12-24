package org.haruyq.mediasystems.platform;

import java.util.List;
import java.util.NoSuchElementException;

/** Java 17 compatible list helpers replacing JDK 21 {@code SequencedCollection} convenience methods. */
public final class MsLists {
    private MsLists() {
    }

    public static <T> T first(List<T> list) {
        if (list.isEmpty()) {
            throw new NoSuchElementException();
        }
        return list.get(0);
    }

    public static <T> T last(List<T> list) {
        if (list.isEmpty()) {
            throw new NoSuchElementException();
        }
        return list.get(list.size() - 1);
    }

    public static <T> T removeFirst(List<T> list) {
        if (list.isEmpty()) {
            throw new NoSuchElementException();
        }
        return list.remove(0);
    }

    public static <T> T removeLast(List<T> list) {
        if (list.isEmpty()) {
            throw new NoSuchElementException();
        }
        return list.remove(list.size() - 1);
    }
}
