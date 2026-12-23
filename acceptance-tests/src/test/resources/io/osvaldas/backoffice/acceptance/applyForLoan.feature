Feature: User can take a loan

  Scenario: Apply for successful loan
    Given client is registered
    And client is activated
    And client gets an email to choose a password

    When loan is taken with amount 50
    Then loan is given

    When extension is taken
    Then extension is given