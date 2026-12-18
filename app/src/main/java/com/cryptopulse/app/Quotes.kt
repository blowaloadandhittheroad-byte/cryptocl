package com.cryptopulse.app

data class Quote(val text: String, val author: String, val kind: String)

object Quotes {
    private const val FIN = "Money"
    private const val MOT = "Mindset"

    val all = listOf(
        Quote("Rule No. 1: Never lose money. Rule No. 2: Never forget rule No. 1.", "Warren Buffett", FIN),
        Quote("Be fearful when others are greedy and greedy when others are fearful.", "Warren Buffett", FIN),
        Quote("Price is what you pay. Value is what you get.", "Warren Buffett", FIN),
        Quote("Risk comes from not knowing what you're doing.", "Warren Buffett", FIN),
        Quote("The stock market is a device for transferring money from the impatient to the patient.", "Warren Buffett", FIN),
        Quote("The market can stay irrational longer than you can stay solvent.", "Attributed to John Maynard Keynes", FIN),
        Quote("An investment in knowledge pays the best interest.", "Benjamin Franklin", FIN),
        Quote("Beware of little expenses. A small leak will sink a great ship.", "Benjamin Franklin", FIN),
        Quote("The four most dangerous words in investing are: 'this time it's different.'", "Sir John Templeton", FIN),
        Quote("Bull markets are born on pessimism, grow on skepticism, mature on optimism, and die on euphoria.", "Sir John Templeton", FIN),
        Quote("It was never my thinking that made the big money for me. It always was my sitting.", "Jesse Livermore", FIN),
        Quote("There is a time to go long, a time to go short, and a time to go fishing.", "Jesse Livermore", FIN),
        Quote("Cut your losses short and let your profits run.", "Trading proverb", FIN),
        Quote("Plan the trade, trade the plan.", "Trading proverb", FIN),
        Quote("Know what you own, and know why you own it.", "Peter Lynch", FIN),
        Quote("In investing, what is comfortable is rarely profitable.", "Robert Arnott", FIN),
        Quote("The individual investor should act consistently as an investor and not as a speculator.", "Benjamin Graham", FIN),
        Quote("Do not save what is left after spending, but spend what is left after saving.", "Warren Buffett", FIN),
        Quote("Wide diversification is only required when investors do not understand what they are doing.", "Warren Buffett", FIN),
        Quote("Leverage is the only way a smart person can go broke.", "Charlie Munger (paraphrased)", FIN),
        Quote("The big money is not in the buying and selling, but in the waiting.", "Charlie Munger", FIN),
        Quote("Compound interest is the eighth wonder of the world.", "Attributed to Albert Einstein", FIN),
        Quote("Don't look for the needle in the haystack. Just buy the haystack.", "John C. Bogle", FIN),
        Quote("Markets are never wrong — opinions often are.", "Jesse Livermore", FIN),

        Quote("The best time to plant a tree was 20 years ago. The second best time is now.", "Proverb", MOT),
        Quote("Luck is what happens when preparation meets opportunity.", "Seneca", MOT),
        Quote("We suffer more often in imagination than in reality.", "Seneca", MOT),
        Quote("You have power over your mind, not outside events. Realize this, and you will find strength.", "Marcus Aurelius", MOT),
        Quote("Well done is better than well said.", "Benjamin Franklin", MOT),
        Quote("It does not matter how slowly you go as long as you do not stop.", "Attributed to Confucius", MOT),
        Quote("The secret of getting ahead is getting started.", "Attributed to Mark Twain", MOT),
        Quote("Whether you think you can, or you think you can't, you're right.", "Henry Ford", MOT),
        Quote("Discipline is the bridge between goals and accomplishment.", "Jim Rohn", MOT),
        Quote("Success is not final, failure is not fatal: it is the courage to continue that counts.", "Attributed to Winston Churchill", MOT),
        Quote("Opportunities multiply as they are seized.", "Sun Tzu", MOT),
        Quote("Patience is bitter, but its fruit is sweet.", "Attributed to Aristotle", MOT),
        Quote("He who is not courageous enough to take risks will accomplish nothing in life.", "Muhammad Ali", MOT),
        Quote("Every 'no' gets you closer to a 'yes'.", "Sales proverb", MOT),
        Quote("Don't count the days, make the days count.", "Muhammad Ali", MOT),
        Quote("First, have a definite, clear practical ideal; a goal, an objective.", "Aristotle", MOT),
        Quote("Small daily improvements are the key to staggering long-term results.", "Proverb", MOT),
        Quote("Fall seven times, stand up eight.", "Japanese proverb", MOT),
    )

    fun random(except: Quote? = null): Quote {
        var q = all.random()
        while (q == except && all.size > 1) q = all.random()
        return q
    }

    fun ofTheDay(): Quote = all[(java.time.LocalDate.now().toEpochDay() % all.size).toInt()]
}
