package mu.smalltalk.Services;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

/** Motivational quotes from the ZenQuotes REST API, with a local list when it is unavailable. */
@Service
public class QuoteService {

    public record Quote(String text, String author) { }

    /** The fields of the API response: q is the text and a is the author. */
    record ZenQuote(String q, String a) { }

    private static final Logger log = LoggerFactory.getLogger(QuoteService.class);
    private static final String URL = "https://zenquotes.io/api/random";

    private static final List<Quote> LOCAL_QUOTES = List.of(
            new Quote("The only way to do great work is to love what you do.", "Steve Jobs"),
            new Quote("Innovation distinguishes between a leader and a follower.", "Steve Jobs"),
            new Quote("Your limitation—it's only your imagination.", "Anonymous"),
            new Quote("Push yourself, because no one else is going to do it for you.", "Anonymous"),
            new Quote("Great things never come from comfort zones.", "Anonymous"),
            new Quote("Dream it. Wish it. Do it.", "Anonymous"),
            new Quote("Don't stop when you're tired. Stop when you're done.", "Anonymous"));

    private final RestTemplate restTemplate;

    public QuoteService() {
        SimpleClientHttpRequestFactory requests = new SimpleClientHttpRequestFactory();
        requests.setConnectTimeout(Duration.ofSeconds(2));
        requests.setReadTimeout(Duration.ofSeconds(2));
        this.restTemplate = new RestTemplate(requests);
    }

    public Quote getRandomMotivationalQuote() {
        try {
            ZenQuote[] response = restTemplate.getForObject(URL, ZenQuote[].class);
            if (response != null && response.length > 0 && response[0].q() != null && response[0].a() != null) {
                return new Quote(response[0].q(), response[0].a());
            }
        } catch (RestClientException e) {
            log.debug("ZenQuotes is unavailable, using a local quote", e);
        }
        return LOCAL_QUOTES.get(ThreadLocalRandom.current().nextInt(LOCAL_QUOTES.size()));
    }
}
