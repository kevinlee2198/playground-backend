package com.wilton.playground.common.util;

import java.util.Iterator;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import org.springframework.data.util.Pair;

public final class StreamUtil {

    private StreamUtil() {}

    public static <A, B> Stream<Pair<A, B>> zip(Stream<A> as, Stream<B> bs) {
        Iterator<A> i1 = as.iterator();
        Iterator<B> i2 = bs.iterator();

        Iterable<Pair<A, B>> i = () -> new Iterator<>() {
            public boolean hasNext() {
                return i1.hasNext() && i2.hasNext();
            }

            public Pair<A, B> next() {
                return Pair.of(i1.next(), i2.next());
            }
        };
        return StreamSupport.stream(i.spliterator(), false);
    }
}
