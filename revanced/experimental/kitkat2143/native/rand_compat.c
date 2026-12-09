#include <pthread.h>
#include <stdint.h>

/* Bionic exports these functions from API 21. On newer systems keep using
 * libc's shared state, including state selected through initstate/setstate. */
extern long random(void) __attribute__((weak));
extern void srandom(unsigned int) __attribute__((weak));

/* API 24 Bionic uses the default degree-31 BSD generator for rand/srand.
 * KitKat's header-only rand uses a different generator (lrand48). */
enum { DEGREE = 31, SEPARATION = 3 };
static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static uint32_t state[DEGREE];
static unsigned int front, rear;
static int initialized;

static int next_value(void) {
    state[front] += state[rear];
    int value = (int)(state[front] >> 1);
    front = (front + 1) % DEGREE;
    rear = (rear + 1) % DEGREE;
    return value;
}

static void seed_state(unsigned int seed) {
    state[0] = seed;
    /* Bionic interprets the initial word as signed, including high-bit seeds. */
    int64_t word = (int32_t)seed;
    for (unsigned int i = 1; i < DEGREE; ++i) {
        word = (16807 * word) % INT32_MAX;
        if (word <= 0) word += INT32_MAX;
        state[i] = (uint32_t)word;
    }
    front = SEPARATION;
    rear = 0;
    for (unsigned int i = 0; i < 10 * DEGREE; ++i) next_value();
    initialized = 1;
}

int rand(void) {
    if (random && srandom) return (int)random();
    pthread_mutex_lock(&lock);
    if (!initialized) seed_state(1);
    int value = next_value();
    pthread_mutex_unlock(&lock);
    return value;
}

void srand(unsigned int seed) {
    if (random && srandom) {
        srandom(seed);
        return;
    }
    pthread_mutex_lock(&lock);
    seed_state(seed);
    pthread_mutex_unlock(&lock);
}
